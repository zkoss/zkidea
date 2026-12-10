package org.zkoss.zkidea.completion;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.IdSpaceScope;
import org.zkoss.zkidea.dom.ZulDomUtil;

/**
 * Completes ZK implicit object names ({@code self}, {@code event}, ...) and the component ids
 * visible at the caret at the start of a name in zscript code (issue #4): the value of an
 * {@code onXxx} attribute, the text of {@code <attribute name="onXxx">} and the text of
 * {@code <zscript>}. Members after a {@code .} are not completed.
 */
public class ZkImplicitVariableCompletionContributor extends CompletionContributor {

    private static final Pattern EVENT_HANDLER_NAME = Pattern.compile("on[A-Z]\\w*");
    private static final Pattern MODEL_TEMPLATE_NAME = Pattern.compile("model(:.*)?");

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        if (!ZulDomUtil.isZKFile(parameters.getOriginalFile())) {
            return;
        }
        Optional<XmlTag> codeTag = findZscriptCodeTag(parameters.getPosition());
        if (codeTag.isEmpty()) {
            return;
        }
        CharSequence text = parameters.getEditor().getDocument().getCharsSequence();
        int nameStart = identifierStart(text, parameters.getOffset());
        boolean isMemberName = nameStart > 0 && text.charAt(nameStart - 1) == '.';
        if (isMemberName) {
            return;
        }
        String prefix = text.subSequence(nameStart, parameters.getOffset()).toString();
        addNames(codeTag.get(), result.withPrefixMatcher(prefix));
    }

    /**
     * Ranks the ids nearest ID space first, then the implicit objects. All priorities are below
     * the default 0, so that the other contributors' items, such as {@code @command()} on an MVVM
     * page, stay above these names.
     */
    private static void addNames(XmlTag codeTag, CompletionResultSet names) {
        List<IdSpaceScope.ComponentId> componentIds = IdSpaceScope.visibleIds(codeTag);
        double priority = -1;
        for (IdSpaceScope.ComponentId componentId : componentIds) {
            names.addElement(PrioritizedLookupElement.withPriority(
                    LookupElementBuilder.create(componentId.id())
                            .withIcon(AllIcons.Nodes.Field)
                            .withTypeText(componentId.tagName()),
                    priority--));
        }
        addImplicitObjects(ImplicitObject.EVERYWHERE, priority, names);
        if (seesForEachVariables(codeTag)) {
            addImplicitObjects(ImplicitObject.IN_FOR_EACH, priority, names);
        }
    }

    private static void addImplicitObjects(List<ImplicitObject> implicitObjects, double priority,
                                           CompletionResultSet names) {
        for (ImplicitObject implicitObject : implicitObjects) {
            names.addElement(PrioritizedLookupElement.withPriority(
                    LookupElementBuilder.create(implicitObject.name())
                            .withIcon(AllIcons.Nodes.Variable)
                            .withTypeText(implicitObject.typeShortName()),
                    priority));
        }
    }

    /**
     * Returns the ZUL tag that holds the zscript code at {@code position}: the tag of an event
     * handler attribute, or an {@code <attribute name="onXxx">} or {@code <zscript>} whose text it
     * is in. A tag in another namespace, such as a native {@code <n:div onClick="...">}, holds no
     * zscript.
     */
    private static Optional<XmlTag> findZscriptCodeTag(PsiElement position) {
        return findCodeTag(position).filter(ZulDomUtil::isZulTag);
    }

    private static Optional<XmlTag> findCodeTag(PsiElement position) {
        XmlAttributeValue attributeValue =
                PsiTreeUtil.getParentOfType(position, XmlAttributeValue.class);
        if (attributeValue != null) {
            return isZscriptHandler(attributeValue)
                    ? Optional.of(((XmlAttribute) attributeValue.getParent()).getParent())
                    : Optional.empty();
        }
        XmlText bodyText = PsiTreeUtil.getParentOfType(position, XmlText.class, true, XmlTag.class);
        if (bodyText == null) {
            return Optional.empty();
        }
        XmlTag bodyTag = bodyText.getParentTag();
        return bodyTag != null && hasZscriptBody(bodyTag) ? Optional.of(bodyTag) : Optional.empty();
    }

    /**
     * An unprefixed {@code onXxx} attribute: a prefixed one such as {@code w:onClick} is
     * client-side JavaScript. A value starting with {@code @} is an MVVM binding, completed
     * elsewhere.
     */
    private static boolean isZscriptHandler(XmlAttributeValue attributeValue) {
        XmlAttribute attribute = (XmlAttribute) attributeValue.getParent();
        return attribute.getNamespacePrefix().isEmpty()
                && EVENT_HANDLER_NAME.matcher(attribute.getName()).matches()
                && !attributeValue.getValue().stripLeading().startsWith("@");
    }

    private static boolean hasZscriptBody(XmlTag tag) {
        switch (tag.getLocalName()) {
            case "zscript":
                return true;
            case "attribute":
                String attributeName = tag.getAttributeValue("name");
                return attributeName != null && EVENT_HANDLER_NAME.matcher(attributeName).matches();
            default:
                return false;
        }
    }

    /**
     * Only a {@code <zscript>} runs while ZK creates a {@code forEach} element or a model
     * template's items; ZK resets {@code each} and {@code forEachStatus} before any event listener
     * runs.
     */
    private static boolean seesForEachVariables(XmlTag codeTag) {
        return "zscript".equals(codeTag.getLocalName()) && isCreatedPerItem(codeTag);
    }

    private static boolean isCreatedPerItem(XmlTag codeTag) {
        for (XmlTag tag = codeTag; tag != null; tag = tag.getParentTag()) {
            if (tag.getAttribute("forEach") != null || isModelTemplate(tag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A component rendering its model through a template, such as {@code ListboxDataLoader},
     * passes a resolver of {@code each} and {@code forEachStatus} to {@code Template.create},
     * which adds it to the execution only while the items are created.
     */
    private static boolean isModelTemplate(XmlTag tag) {
        String templateName = tag.getAttributeValue("name");
        return "template".equals(tag.getLocalName()) && templateName != null
                && MODEL_TEMPLATE_NAME.matcher(templateName).matches();
    }

    /** Returns where the identifier ending at {@code caret} starts, or {@code caret} if none. */
    private static int identifierStart(CharSequence text, int caret) {
        int start = caret;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        return start;
    }
}
