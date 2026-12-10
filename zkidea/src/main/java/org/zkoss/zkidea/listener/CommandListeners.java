package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.xml.XmlAttributeValue;
import org.zkoss.zkidea.reference.ZkCommandReference;

/**
 * S2: the {@code @command} and {@code @global-command} bindings of one event attribute.
 * <p>
 * The entries come from the attribute text, so a binding is listed even when its handler does
 * not resolve; the existing {@link ZkCommandReference}s supply only the handler method. They
 * cannot tell a command from a global command, and the {@code before}/{@code after} parameters
 * create them too, so each reference is matched to a binding by the range of its name.
 */
final class CommandListeners {

    private static final String COMMAND = "command";

    /**
     * {@code @command(} or {@code @global-command(}, then either a quoted literal name or an
     * expression up to the closing parenthesis.
     */
    private static final Pattern COMMAND_BINDING = Pattern.compile(
            "@(?<annotation>command|global-command)\\s*\\(\\s*"
            + "(?:(?<quote>['\"])(?<name>[^'\"]+)\\k<quote>|(?<expression>[^)]*))");

    private CommandListeners() {
    }

    /** Returns one entry per command binding in {@code value}; empty when it has none. */
    static List<ListenerEntry> of(String event, XmlAttributeValue value) {
        List<ListenerEntry> entries = new ArrayList<>();
        Matcher matcher = COMMAND_BINDING.matcher(value.getValue());
        while (matcher.find()) {
            entries.add(entry(event, value, matcher));
        }
        return entries;
    }

    private static ListenerEntry entry(String event, XmlAttributeValue value, Matcher binding) {
        String annotation = binding.group("annotation");
        ListenerSource source = COMMAND.equals(annotation)
                ? ListenerSource.COMMAND : ListenerSource.GLOBAL_COMMAND;
        String name = binding.group("name");
        if (name == null) {
            String expression = binding.group("expression").trim();
            return ListenerEntry.undetermined(event, source, null,
                    "@" + annotation + "(" + expression + ")");
        }
        TextRange nameRange = new TextRange(binding.start("name"), binding.end("name"))
                .shiftRight(valueStartInElement(value));
        PsiMethod handler = resolveHandler(value, nameRange).orElse(null);
        return ListenerEntry.determined(event, source, handler,
                "@" + annotation + "('" + name + "')");
    }

    private static Optional<PsiMethod> resolveHandler(XmlAttributeValue value,
                                                      TextRange nameRange) {
        for (PsiReference reference : value.getReferences()) {
            if (reference instanceof ZkCommandReference
                    && reference.getRangeInElement().equals(nameRange)) {
                PsiElement handler = reference.resolve();
                return handler instanceof PsiMethod method ? Optional.of(method) : Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static int valueStartInElement(XmlAttributeValue value) {
        return value.getValueTextRange().getStartOffset() - value.getTextRange().getStartOffset();
    }
}
