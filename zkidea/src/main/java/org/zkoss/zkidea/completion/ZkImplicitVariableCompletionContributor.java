package org.zkoss.zkidea.completion;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
 * {@code <zscript>}. Nothing is completed after a {@code .}, in a string literal or comment, or in
 * code that is an MVVM annotation.
 */
public class ZkImplicitVariableCompletionContributor extends CompletionContributor {

    private static final Pattern EVENT_HANDLER_NAME = Pattern.compile("on[A-Z]\\w*");
    private static final Pattern MODEL_TEMPLATE_NAME = Pattern.compile("model(:.*)?");
    /**
     * A string literal or comment that does not end in the code; the same value as "not found" of
     * {@link String#indexOf}, whose result {@code endOfToken} returns as is.
     */
    private static final int NOT_CLOSED = -1;
    private static final String LINE_COMMENT_START = "//";
    private static final String BLOCK_COMMENT_START = "/*";
    private static final String BLOCK_COMMENT_END = "*/";

    /**
     * The zscript code at the caret: the ZUL tag that holds it and the code text before the caret,
     * with XML entities decoded and CDATA markers dropped.
     */
    private record ZscriptCode(XmlTag tag, String textBeforeCaret) {
    }

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        if (!ZulDomUtil.isZKFile(parameters.getOriginalFile())) {
            return;
        }
        Optional<ZscriptCode> code =
                findZscriptCode(parameters.getPosition(), parameters.getOffset());
        if (code.isEmpty()) {
            return;
        }
        String codeBeforeCaret = code.get().textBeforeCaret();
        if (isMvvmAnnotation(codeBeforeCaret) || endsInStringOrComment(codeBeforeCaret)) {
            return;
        }
        int nameStart = identifierStart(codeBeforeCaret);
        if (followsDot(codeBeforeCaret, nameStart)) {
            return;
        }
        addNames(code.get().tag(), result.withPrefixMatcher(codeBeforeCaret.substring(nameStart)));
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
        addImplicitObjects(implicitObjectsNotHiddenByIds(codeTag, componentIds), priority, names);
    }

    /**
     * Returns the implicit objects the code in {@code codeTag} can use, less those named like a
     * visible id: ZK's {@code GenericInterpreter.getFromNamespace} looks up fellows before implicit
     * objects.
     */
    private static List<ImplicitObject> implicitObjectsNotHiddenByIds(
            XmlTag codeTag, List<IdSpaceScope.ComponentId> componentIds) {
        Set<String> ids = componentIds.stream()
                .map(IdSpaceScope.ComponentId::id)
                .collect(Collectors.toSet());
        Stream<ImplicitObject> implicitObjects = ImplicitObject.EVERYWHERE.stream();
        if (seesForEachVariables(codeTag)) {
            implicitObjects = Stream.concat(implicitObjects, ImplicitObject.IN_FOR_EACH.stream());
        }
        return implicitObjects
                .filter(implicitObject -> !ids.contains(implicitObject.name()))
                .collect(Collectors.toList());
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
     * Returns the zscript code at {@code position}: the value of an event handler attribute, or
     * the text of an {@code <attribute name="onXxx">} or {@code <zscript>}. A tag in another
     * namespace, such as a native {@code <n:div onClick="...">}, holds no zscript.
     * {@code position} is in the completion copy of the file, which matches the editor text before
     * {@code caret}.
     */
    private static Optional<ZscriptCode> findZscriptCode(PsiElement position, int caret) {
        return findCode(position, caret).filter(code -> ZulDomUtil.isZulTag(code.tag()));
    }

    private static Optional<ZscriptCode> findCode(PsiElement position, int caret) {
        XmlAttributeValue attributeValue =
                PsiTreeUtil.getParentOfType(position, XmlAttributeValue.class);
        if (attributeValue != null) {
            return isZscriptHandler(attributeValue)
                    ? Optional.of(handlerCode(attributeValue, caret))
                    : Optional.empty();
        }
        XmlText bodyText = PsiTreeUtil.getParentOfType(position, XmlText.class, true, XmlTag.class);
        if (bodyText == null) {
            return Optional.empty();
        }
        XmlTag bodyTag = bodyText.getParentTag();
        return bodyTag != null && hasZscriptBody(bodyTag)
                ? Optional.of(bodyCode(bodyTag, bodyText, caret))
                : Optional.empty();
    }

    /**
     * An unprefixed {@code onXxx} attribute: a prefixed one such as {@code w:onClick} is
     * client-side JavaScript.
     */
    private static boolean isZscriptHandler(XmlAttributeValue attributeValue) {
        XmlAttribute attribute = (XmlAttribute) attributeValue.getParent();
        return attribute.getNamespacePrefix().isEmpty()
                && EVENT_HANDLER_NAME.matcher(attribute.getName()).matches();
    }

    private static ZscriptCode handlerCode(XmlAttributeValue attributeValue, int caret) {
        XmlAttribute attribute = (XmlAttribute) attributeValue.getParent();
        int caretInValue = caret - attributeValue.getValueTextRange().getStartOffset();
        String code =
                attribute.getDisplayValue().substring(0, attribute.physicalToDisplay(caretInValue));
        return new ZscriptCode(attribute.getParent(), code);
    }

    private static ZscriptCode bodyCode(XmlTag bodyTag, XmlText bodyText, int caret) {
        int caretInText = caret - bodyText.getTextRange().getStartOffset();
        String code = bodyText.getValue().substring(0, bodyText.physicalToDisplay(caretInText));
        return new ZscriptCode(bodyTag, code);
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

    /** Code that starts with {@code @}, such as {@code @command('save')}, is an MVVM annotation. */
    private static boolean isMvvmAnnotation(String code) {
        return code.stripLeading().startsWith("@");
    }

    /**
     * Whether {@code code} ends inside a string literal ({@code '...'} or {@code "..."}, with
     * backslash escapes), a {@code //} line comment or a {@code /*} block comment.
     */
    private static boolean endsInStringOrComment(String code) {
        int index = 0;
        while (index < code.length()) {
            int tokenEnd = endOfToken(code, index);
            if (tokenEnd == NOT_CLOSED) {
                return true;
            }
            index = tokenEnd + 1;
        }
        return false;
    }

    /**
     * Returns the index of the last character of the string literal or comment that starts at
     * {@code start}, {@code start} itself if none starts there, or {@link #NOT_CLOSED} if it does
     * not end in {@code code}.
     */
    private static int endOfToken(String code, int start) {
        if (code.startsWith(LINE_COMMENT_START, start)) {
            return code.indexOf('\n', start);
        }
        if (code.startsWith(BLOCK_COMMENT_START, start)) {
            int commentClose =
                    code.indexOf(BLOCK_COMMENT_END, start + BLOCK_COMMENT_START.length());
            return commentClose == NOT_CLOSED
                    ? NOT_CLOSED
                    : commentClose + BLOCK_COMMENT_END.length() - 1;
        }
        char first = code.charAt(start);
        return first == '"' || first == '\'' ? closingQuote(code, start) : start;
    }

    private static int closingQuote(String code, int openingQuote) {
        char quote = code.charAt(openingQuote);
        int index = openingQuote + 1;
        while (index < code.length()) {
            char current = code.charAt(index);
            if (current == quote) {
                return index;
            }
            if (current == '\\') {
                index++; // skips the escaped character
            }
            index++;
        }
        return NOT_CLOSED;
    }

    /** Returns where the identifier at the end of {@code code} starts, or its length if none. */
    private static int identifierStart(String code) {
        int start = code.length();
        while (start > 0 && Character.isJavaIdentifierPart(code.charAt(start - 1))) {
            start--;
        }
        return start;
    }

    /** Whether a {@code .} precedes {@code nameStart}, possibly across whitespace. */
    private static boolean followsDot(String code, int nameStart) {
        int index = nameStart;
        while (index > 0 && Character.isWhitespace(code.charAt(index - 1))) {
            index--;
        }
        return index > 0 && code.charAt(index - 1) == '.';
    }
}
