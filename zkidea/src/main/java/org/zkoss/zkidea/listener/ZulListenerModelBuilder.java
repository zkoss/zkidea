package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;

/** Collects the event listeners of one ZUL page into a {@link ZulListenerModel}. */
final class ZulListenerModelBuilder {

    private static final String ATTRIBUTE_ELEMENT = "attribute";
    private static final String NAME_ATTRIBUTE = "name";
    private static final String ZSCRIPT_DETAIL = "zscript";
    private static final String ATTRIBUTE_ELEMENT_DETAIL = "<attribute>";
    private static final String CLIENT_DETAIL = "client";
    private static final String FORWARD_ATTRIBUTE = "forward";
    private static final String FORWARD_DETAIL = "forward → ";
    private static final String ID = "id";

    private final IdSpaceIndex index;
    private final ForwardResolver forwardResolver;
    private final Map<XmlTag, List<ListenerEntry>> entriesByTag = new HashMap<>();
    private final List<UnresolvedForward> unresolvedForwards = new ArrayList<>();
    private final List<UnmatchedSelector> unmatchedSelectors = new ArrayList<>();
    private final List<XmlTag> applyTags = new ArrayList<>();

    private ZulListenerModelBuilder(IdSpaceIndex index, ForwardResolver forwardResolver) {
        this.index = index;
        this.forwardResolver = forwardResolver;
    }

    static ZulListenerModel build(XmlFile file) {
        IdSpaceIndex index = IdSpaceIndex.of(file);
        ZulListenerModelBuilder builder =
                new ZulListenerModelBuilder(index, ForwardResolver.of(file, index));
        XmlTag root = file.getRootTag();
        if (root == null) {
            return new ZulListenerModel(Map.of(), List.of(), List.of());
        }
        builder.visit(root);
        builder.collectComposerListeners();
        return new ZulListenerModel(builder.entriesInDocumentOrder(root),
                builder.unresolvedForwards, builder.unmatchedSelectors);
    }

    /** Collects the listeners each tag declares itself, and notes the tags that apply composers. */
    private void visit(XmlTag tag) {
        ProgressManager.checkCanceled();
        if (ComponentTags.isComponent(tag)) {
            collectAttributeListeners(tag);
            collectAttributeElementListeners(tag);
            collectForwardListeners(tag);
            if (tag.getAttribute(ComposerListeners.APPLY_ATTRIBUTE) != null) {
                applyTags.add(tag);
            }
        }
        for (XmlTag child : tag.getSubTags()) {
            visit(child);
        }
    }

    /** S1, S2 and S8: {@code onClick="..."} and {@code w:onClick="..."}. */
    private void collectAttributeListeners(XmlTag tag) {
        for (XmlAttribute attribute : tag.getAttributes()) {
            String event = attribute.getLocalName();
            if (!ComponentTags.isEventName(event)) {
                continue;
            }
            if (ComponentTags.isClient(attribute)) {
                add(tag, clientEntry(event));
            } else if (ComponentTags.isUnprefixed(attribute)) {
                collectServerListeners(tag, event, attribute);
            }
        }
    }

    /** S2 when the value binds commands, S1 otherwise. */
    private void collectServerListeners(XmlTag tag, String event, XmlAttribute attribute) {
        XmlAttributeValue attributeValue = attribute.getValueElement();
        List<ListenerEntry> commands = attributeValue == null
                ? List.of() : CommandListeners.of(event, attributeValue);
        if (commands.isEmpty()) {
            add(tag, ListenerEntry.determined(
                    event, ListenerSource.EVENT_ATTRIBUTE, attribute, ZSCRIPT_DETAIL));
        } else {
            commands.forEach(command -> add(tag, command));
        }
    }

    /** S3 and S8: {@code <attribute name="onClick">} and {@code <attribute w:name="onClick">}. */
    private void collectAttributeElementListeners(XmlTag tag) {
        for (XmlTag child : tag.getSubTags()) {
            if (ATTRIBUTE_ELEMENT.equals(child.getLocalName())) {
                findEventNameAttribute(child).ifPresent(
                        nameAttribute -> add(tag, attributeElementEntry(child, nameAttribute)));
            }
        }
    }

    /** ZK reads the {@code name} of {@code <attribute>} by local name, whatever its prefix. */
    private static Optional<XmlAttribute> findEventNameAttribute(XmlTag attributeElement) {
        for (XmlAttribute attribute : attributeElement.getAttributes()) {
            String propertyName = attribute.getValue();
            if (NAME_ATTRIBUTE.equals(attribute.getLocalName())
                    && propertyName != null && ComponentTags.isEventName(propertyName)) {
                return Optional.of(attribute);
            }
        }
        return Optional.empty();
    }

    private static ListenerEntry attributeElementEntry(XmlTag attributeElement,
                                                       XmlAttribute nameAttribute) {
        String event = nameAttribute.getValue();
        return ComponentTags.isClient(nameAttribute)
                ? clientEntry(event)
                : ListenerEntry.determined(event, ListenerSource.ATTRIBUTE_ELEMENT,
                        attributeElement, ATTRIBUTE_ELEMENT_DETAIL);
    }

    private static ListenerEntry clientEntry(String event) {
        return ListenerEntry.determined(event, ListenerSource.CLIENT, null, CLIENT_DETAIL);
    }

    /** S4: one entry per item of {@code forward="onOK=win.onSubmit, ..."}. */
    private void collectForwardListeners(XmlTag tag) {
        XmlAttribute forward = tag.getAttribute(FORWARD_ATTRIBUTE);
        XmlAttributeValue forwardValue = forward == null ? null : forward.getValueElement();
        if (forwardValue == null) {
            return;
        }
        for (ForwardParser.ForwardSpec spec : ForwardParser.parse(forwardValue.getValue())) {
            ForwardResolver.Resolution resolution = forwardResolver.resolve(tag, spec);
            add(tag, forwardEntry(spec, resolution));
            if (resolution instanceof ForwardResolver.Resolution.NotFound missing) {
                unresolvedForwards.add(unresolvedForward(forwardValue, spec, missing.nameRange()));
            }
        }
    }

    private static ListenerEntry forwardEntry(ForwardParser.ForwardSpec spec,
                                              ForwardResolver.Resolution resolution) {
        if (resolution instanceof ForwardResolver.Resolution.Found found) {
            XmlTag target = found.target();
            String detail = FORWARD_DETAIL + targetLabel(spec, target) + "." + spec.targetEvent();
            return new ListenerEntry(spec.orgEvent(), ListenerSource.FORWARD, target, true, detail,
                    new ForwardTarget(target, spec.targetEvent()));
        }
        // Only a forward with a path can fail to resolve: the default target always exists.
        return ListenerEntry.undetermined(spec.orgEvent(), ListenerSource.FORWARD, null,
                FORWARD_DETAIL + spec.path().text() + "." + spec.targetEvent());
    }

    /** {@code nameRangeInValue} is relative to the value text; the result, to the attribute. */
    private static UnresolvedForward unresolvedForward(XmlAttributeValue forwardValue,
                                                       ForwardParser.ForwardSpec spec,
                                                       TextRange nameRangeInValue) {
        int valueStart = ElementManipulators.getValueTextRange(forwardValue).getStartOffset();
        return new UnresolvedForward(forwardValue, nameRangeInValue.shiftRight(valueStart),
                spec.path().text());
    }

    /** The path as written; for the default target, its id or else its tag name. */
    private static String targetLabel(ForwardParser.ForwardSpec spec, XmlTag target) {
        if (spec.path() != null) {
            return spec.path().text();
        }
        String id = target.getAttributeValue(ID);
        return id != null ? id : "<" + target.getLocalName() + ">";
    }

    /** S5–S7 and R7, after the tag walk: a composer may add listeners to any tag of its scope. */
    private void collectComposerListeners() {
        ComposerListeners composers =
                new ComposerListeners(index, this::add, unmatchedSelectors::add);
        for (XmlTag applyTag : applyTags) {
            ProgressManager.checkCanceled();
            composers.collect(applyTag);
        }
    }

    private Map<XmlTag, List<ListenerEntry>> entriesInDocumentOrder(XmlTag root) {
        Map<XmlTag, List<ListenerEntry>> ordered = new LinkedHashMap<>();
        addInDocumentOrder(root, ordered);
        return ordered;
    }

    private void addInDocumentOrder(XmlTag tag, Map<XmlTag, List<ListenerEntry>> ordered) {
        List<ListenerEntry> entries = entriesByTag.get(tag);
        if (entries != null) {
            ordered.put(tag, entries);
        }
        for (XmlTag child : tag.getSubTags()) {
            addInDocumentOrder(child, ordered);
        }
    }

    /** Lists a listener named twice, as by {@code onClick=#a; onClick=button}, once. */
    private void add(XmlTag tag, ListenerEntry entry) {
        List<ListenerEntry> entries = entriesByTag.computeIfAbsent(tag, key -> new ArrayList<>());
        if (entries.stream().noneMatch(entry::isSameListenerAs)) {
            entries.add(entry);
        }
    }
}
