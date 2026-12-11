package org.zkoss.zkidea.listener;

import java.util.Set;

import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlTag;

/** Which ZUL tags are components, and how ZK reads their attribute names and namespaces. */
final class ComponentTags {

    /** ZUML directives and shadow elements: they never become a component. */
    private static final Set<String> NON_COMPONENTS = Set.of(
            "zk", "attribute", "custom-attributes", "variables", "zscript", "template",
            "apply", "forEach", "if", "choose", "when", "otherwise");

    private static final Set<String> CLIENT_NAMESPACES = Set.of(
            "client", "http://www.zkoss.org/2005/zk/client");

    private static final String EVENT_PREFIX = "on";

    /** R1: the built-in components that implement {@code IdSpace}. {@code panel} does not. */
    private static final Set<String> SPACE_OWNERS = Set.of("window", "idspace", "include");

    private static final Set<String> NATIVE_NAMESPACES = Set.of(
            "native", "http://www.zkoss.org/2005/zk/native");

    private ComponentTags() {
    }

    static boolean isComponent(XmlTag tag) {
        return !NON_COMPONENTS.contains(tag.getLocalName());
    }

    /** Whether the tag is in the native namespace ({@code n:}), i.e. plain HTML output. */
    static boolean isNative(XmlTag tag) {
        return NATIVE_NAMESPACES.contains(tag.getNamespace());
    }

    /** Whether {@code componentName} is a built-in component that owns an ID space. */
    static boolean isSpaceOwnerName(String componentName) {
        return SPACE_OWNERS.contains(componentName);
    }

    /** ZK's {@code Events.isValid}: {@code on} followed by an upper-case letter. */
    static boolean isEventName(String name) {
        int prefixLength = EVENT_PREFIX.length();
        return name.length() > prefixLength && name.startsWith(EVENT_PREFIX)
                && Character.isUpperCase(name.charAt(prefixLength));
    }

    /** Whether the attribute is in the client namespace ({@code w:}), i.e. runs in the browser. */
    static boolean isClient(XmlAttribute attribute) {
        return CLIENT_NAMESPACES.contains(attribute.getNamespace());
    }

    /** Whether the attribute has no namespace prefix, so ZK reads it as a component property. */
    static boolean isUnprefixed(XmlAttribute attribute) {
        return attribute.getNamespacePrefix().isEmpty();
    }
}
