package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionSorter;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.PrefixMatcher;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.codeInsight.lookup.LookupElementWeigher;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.dom.ZkVersion;
import org.zkoss.zkidea.dom.ZkVersionDetector;
import org.zkoss.zkidea.lang.ZulSchemaProvider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Completes attribute names and values in a ZUL {@code <custom-attributes>} (issue #65): the
 * element's own attributes and the library properties settable at page or component scope, from
 * {@link CustomAttributesCatalog}. A property newer than the module's ZK version is left out; with
 * no known version, every property is offered. Only completion: names outside the catalog stay valid.
 *
 * <p>Registered with {@code order="first"}: items of a different relevance sorter form their own
 * block in the popup, and without it the platform's {@code xml:base}, {@code xml:id}, ... lead.
 */
public class CustomAttributesCompletionContributor extends CompletionContributor implements DumbAware {

    private static final String CUSTOM_ATTRIBUTES = "custom-attributes";
    private static final String ZUL_EXTENSION = "zul";
    /** The shorthand ZK and {@link ZulSchemaProvider} accept for the ZUL namespace. */
    private static final String ZUL_SHORTHAND_NAMESPACE = "zul";
    private static final String COMPONENT_PROPERTY_PREFIX = "org.zkoss.zul.";

    /** The platform weigher that lifts an item whose lookup string starts another one's. */
    private static final String LIFT_SHORTER_WEIGHER = "liftShorter";

    private static final String EQUALS_AND_QUOTES = "=\"\"";
    private static final int CARET_INSIDE_QUOTES = 2;

    /** Adds {@code =""} with the caret inside, unless a value follows already. */
    private static final InsertHandler<LookupElement> VALUE_QUOTES = (context, item) -> {
        Document document = context.getDocument();
        int tailOffset = context.getTailOffset();
        if (tailOffset < document.getTextLength() && document.getCharsSequence().charAt(tailOffset) == '=') {
            return;
        }
        document.insertString(tailOffset, EQUALS_AND_QUOTES);
        context.getEditor().getCaretModel().moveToOffset(tailOffset + CARET_INSIDE_QUOTES);
        AutoPopupController.getInstance(context.getProject()).scheduleAutoPopup(context.getEditor());
    };

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        PsiElement position = parameters.getPosition();
        PsiElement parent = position.getParent();
        if (parent instanceof XmlAttribute attribute && isInCustomAttributes(attribute, parameters)) {
            addNames(parameters, attribute, result);
        } else if (parent instanceof XmlAttributeValue value && value.getParent() instanceof XmlAttribute attribute
                && isInCustomAttributes(attribute, parameters)) {
            addValues(parameters, attribute.getName(), result);
        }
    }

    private static boolean isInCustomAttributes(@NotNull XmlAttribute attribute,
                                                @NotNull CompletionParameters parameters) {
        return isZulCustomAttributes(attribute.getParent(), parameters.getOriginalFile());
    }

    /** Whether {@code tag} is a ZUL {@code <custom-attributes>} in a {@code .zul} file. */
    static boolean isZulCustomAttributes(@Nullable XmlTag tag, @NotNull PsiFile file) {
        return FileUtilRt.extensionEquals(file.getName(), ZUL_EXTENSION)
                && tag != null && CUSTOM_ATTRIBUTES.equals(tag.getLocalName()) && isZulNamespace(tag.getNamespace());
    }

    /** A tag without any {@code xmlns} has an empty namespace, which is how most ZUL files look. */
    private static boolean isZulNamespace(@NotNull String namespace) {
        return namespace.isEmpty() || ZulSchemaProvider.ZUL_SCHEMA_URL.equals(namespace)
                || ZUL_SHORTHAND_NAMESPACE.equals(namespace);
    }

    private static void addNames(@NotNull CompletionParameters parameters, @NotNull XmlAttribute completed,
                                 @NotNull CompletionResultSet result) {
        CompletionResultSet names = withNameRanking(parameters, completed.getParent(), result);
        Set<String> present = namesOnTagOtherThan(completed);
        Optional<ZkVersion> version = moduleVersion(parameters.getOriginalFile());
        for (CustomAttribute attribute : CustomAttributesCatalog.elementAttributes()) {
            if (!present.contains(attribute.name())) {
                names.addElement(nameItem(attribute));
            }
        }
        for (CustomAttribute property : CustomAttributesCatalog.libraryProperties()) {
            if (!present.contains(property.name()) && version.map(property::isAvailableIn).orElse(true)) {
                names.addElement(nameItem(property));
            }
        }
    }

    /**
     * Ranks by {@link NameRank} ahead of the platform's "liftShorter", which would otherwise lift
     * {@code org.zkoss.zul.image.preload} (lookup string {@code preload}) above
     * {@code org.zkoss.zul.listbox.preloadSize} inside a listbox.
     */
    @NotNull
    private static CompletionResultSet withNameRanking(@NotNull CompletionParameters parameters,
                                                       @NotNull XmlTag customAttributes,
                                                       @NotNull CompletionResultSet result) {
        // A dotted name is one XML name token; the default prefix may stop at a dot.
        PrefixMatcher matcher = result.getPrefixMatcher().cloneWithPrefix(textBeforeCaret(parameters));
        CompletionSorter sorter = CompletionSorter.defaultSorter(parameters, matcher)
                .weighBefore(LIFT_SHORTER_WEIGHER, new NameRankWeigher(parentComponentOf(customAttributes)));
        return result.withPrefixMatcher(matcher).withRelevanceSorter(sorter);
    }

    private static void addValues(@NotNull CompletionParameters parameters, @NotNull String attributeName,
                                  @NotNull CompletionResultSet result) {
        CompletionResultSet values = result.withPrefixMatcher(textBeforeCaret(parameters));
        CustomAttributesCatalog.find(attributeName).ifPresent(attribute ->
                attribute.values().forEach(value -> values.addElement(LookupElementBuilder.create(value))));
    }

    /** The text of the token at the caret, from its start to the caret. */
    @NotNull
    private static String textBeforeCaret(@NotNull CompletionParameters parameters) {
        PsiElement position = parameters.getPosition();
        int caretInToken = parameters.getOffset() - position.getTextRange().getStartOffset();
        return position.getText().substring(0, caretInToken);
    }

    @NotNull
    private static Set<String> namesOnTagOtherThan(@NotNull XmlAttribute completed) {
        XmlAttribute[] attributes = completed.getParent().getAttributes();
        return Arrays.stream(attributes)
                .filter(attribute -> attribute != completed)
                .map(XmlAttribute::getName)
                .collect(Collectors.toSet());
    }

    /** The local name of the component holding the tag, or empty at the top level. */
    @NotNull
    private static String parentComponentOf(@NotNull XmlTag tag) {
        XmlTag parent = tag.getParentTag();
        return parent == null ? "" : parent.getLocalName();
    }

    @NotNull
    private static Optional<ZkVersion> moduleVersion(@NotNull PsiFile originalFile) {
        Module module = ModuleUtilCore.findModuleForFile(originalFile);
        return module == null ? Optional.empty() : ZkVersionDetector.zkVersion(module);
    }

    @NotNull
    private static LookupElement nameItem(@NotNull CustomAttribute attribute) {
        String name = attribute.name();
        String lastSegment = name.substring(name.lastIndexOf('.') + 1);
        LookupElementBuilder item = LookupElementBuilder.create(attribute, name)
                .withLookupStrings(List.of(name, lastSegment))
                .withTailText(tailText(attribute), true)
                .withInsertHandler(VALUE_QUOTES);
        return attribute.defaultValue().map(item::withTypeText).orElse(item);
    }

    /** For example " (since 11.0.0, EE)"; empty when there is nothing to say. */
    @NotNull
    private static String tailText(@NotNull CustomAttribute attribute) {
        List<String> parts = new ArrayList<>();
        attribute.since().ifPresent(since -> parts.add("since " + since));
        if (attribute.ee()) {
            parts.add("EE");
        }
        attribute.note().ifPresent(parts::add);
        return parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")";
    }

    private enum NameRank { ELEMENT_ATTRIBUTE, PARENT_COMPONENT_PROPERTY, OTHER_PROPERTY }

    /** The element's own attributes first, then the properties of the component around the tag. */
    private static final class NameRankWeigher extends LookupElementWeigher {

        private final String parentComponent;

        /** @param parentComponent the component holding the tag, or empty at the top level */
        NameRankWeigher(@NotNull String parentComponent) {
            super("customAttributesNameRank");
            this.parentComponent = parentComponent;
        }

        @Override
        public Comparable<NameRank> weigh(@NotNull LookupElement element) {
            if (!(element.getObject() instanceof CustomAttribute attribute)) {
                return NameRank.OTHER_PROPERTY;
            }
            if (CustomAttributesCatalog.elementAttributes().contains(attribute)) {
                return NameRank.ELEMENT_ATTRIBUTE;
            }
            return isParentComponentProperty(attribute) ? NameRank.PARENT_COMPONENT_PROPERTY : NameRank.OTHER_PROPERTY;
        }

        /** As {@code org.zkoss.zul.listbox.rod} is inside a {@code <listbox>}. */
        private boolean isParentComponentProperty(@NotNull CustomAttribute property) {
            return !parentComponent.isEmpty()
                    && property.name().startsWith(COMPONENT_PROPERTY_PREFIX + parentComponent + ".");
        }
    }
}
