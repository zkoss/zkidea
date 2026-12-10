package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.intellij.openapi.progress.ProgressManager;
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

    private final Map<XmlTag, List<ListenerEntry>> entriesByTag = new LinkedHashMap<>();

    private ZulListenerModelBuilder() {
    }

    static ZulListenerModel build(XmlFile file) {
        ZulListenerModelBuilder builder = new ZulListenerModelBuilder();
        XmlTag root = file.getRootTag();
        if (root != null) {
            builder.visit(root);
        }
        return new ZulListenerModel(builder.entriesByTag);
    }

    private void visit(XmlTag tag) {
        ProgressManager.checkCanceled();
        if (ComponentTags.isComponent(tag)) {
            collectAttributeListeners(tag);
            collectAttributeElementListeners(tag);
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

    private void add(XmlTag tag, ListenerEntry entry) {
        entriesByTag.computeIfAbsent(tag, key -> new ArrayList<>()).add(entry);
    }
}
