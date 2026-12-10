package org.zkoss.zkidea.listener;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlProcessingInstruction;

/**
 * The components a page defines with {@code <?component?>} directives, as far as ID spaces
 * care: which are macros, and which own an ID space.
 */
final class ComponentDirectives {

    private static final String DIRECTIVE_START = "<?component";

    /** {@code name="value"} or {@code name='value'} inside a processing instruction. */
    private static final Pattern DIRECTIVE_ATTRIBUTE =
            Pattern.compile("(?<name>[\\w-]+)\\s*=\\s*(?<quote>['\"])(?<value>.*?)\\k<quote>");

    private final Set<String> macros = new HashSet<>();
    private final Set<String> spaceOwners = new HashSet<>();

    private ComponentDirectives() {
    }

    static ComponentDirectives of(XmlFile file) {
        ComponentDirectives directives = new ComponentDirectives();
        for (XmlProcessingInstruction instruction
                : PsiTreeUtil.findChildrenOfType(file, XmlProcessingInstruction.class)) {
            String text = instruction.getText();
            if (text.startsWith(DIRECTIVE_START)) {
                directives.define(attributesOf(text));
            }
        }
        return directives;
    }

    /** A macro's content comes from another file, so it is only known at run time. */
    boolean isMacro(String componentName) {
        return macros.contains(componentName);
    }

    /**
     * R1: a macro that is not inline owns an ID space ({@code HtmlMacroComponent} implements
     * {@code IdSpace}), and so does a component that extends a built-in space owner.
     */
    boolean isSpaceOwner(String componentName) {
        return spaceOwners.contains(componentName);
    }

    private void define(Map<String, String> attributes) {
        String name = attributes.get("name");
        if (name == null) {
            return;
        }
        if (attributes.containsKey("macroURI")) {
            macros.add(name);
            if (!"true".equals(attributes.get("inline"))) {
                spaceOwners.add(name);
            }
        } else if (ComponentTags.isSpaceOwnerName(attributes.getOrDefault("extends", ""))) {
            spaceOwners.add(name);
        }
    }

    private static Map<String, String> attributesOf(String directive) {
        Map<String, String> attributes = new HashMap<>();
        Matcher matcher = DIRECTIVE_ATTRIBUTE.matcher(directive);
        while (matcher.find()) {
            attributes.put(matcher.group("name"), matcher.group("value"));
        }
        return attributes;
    }
}
