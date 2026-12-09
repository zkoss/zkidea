package org.zkoss.zkidea.marble;

import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.lang.ZulSchemaProvider;

import java.util.Set;

/**
 * Which attribute values hold CSS classes in a ZUL page: {@code sclass} and every {@code *Sclass}
 * (e.g. {@code iconSclass}) on a ZUL component, and {@code class} on a native or XHTML element.
 * {@code class} on a ZUL component is not a CSS class.
 */
final class UtilityClassAttributes {

    private static final String SCLASS = "sclass";
    private static final String SCLASS_SUFFIX = "Sclass";
    private static final String CLASS = "class";

    /** The shorthand ZK and {@link ZulSchemaProvider} accept for the ZUL namespace. */
    private static final String ZUL_SHORTHAND_NAMESPACE = "zul";

    /** ZUML directive elements whose attributes are user-defined names, not component properties. */
    private static final Set<String> DIRECTIVE_ELEMENTS = Set.of("custom-attributes", "variables");

    private static final Set<String> NATIVE_NAMESPACES = Set.of(
            "native", "http://www.zkoss.org/2005/zk/native", "xhtml", "http://www.w3.org/1999/xhtml");

    private UtilityClassAttributes() {
    }

    /** Whether {@code element} is the value of an unprefixed attribute that holds CSS classes. */
    static boolean holdsClasses(@NotNull PsiElement element) {
        if (!(element.getParent() instanceof XmlAttribute attribute)
                || attribute.getValueElement() != element
                || !attribute.getNamespacePrefix().isEmpty()) {
            return false;
        }
        XmlTag tag = attribute.getParent();
        String name = attribute.getLocalName();
        return isZulComponent(tag) ? isSclass(name) : CLASS.equals(name) && isNativeElement(tag);
    }

    private static boolean isSclass(@NotNull String attributeName) {
        return SCLASS.equals(attributeName) || attributeName.endsWith(SCLASS_SUFFIX);
    }

    /** Mirrors {@code CtrlKeysAnnotator.isZulTag}: without {@code xmlns}, a tag is a ZUL component. */
    private static boolean isZulComponent(XmlTag tag) {
        if (tag == null || DIRECTIVE_ELEMENTS.contains(tag.getLocalName())) {
            return false;
        }
        String namespace = tag.getNamespace();
        return namespace.isEmpty() || ZulSchemaProvider.ZUL_SCHEMA_URL.equals(namespace)
                || ZUL_SHORTHAND_NAMESPACE.equals(namespace);
    }

    private static boolean isNativeElement(XmlTag tag) {
        return tag != null && NATIVE_NAMESPACES.contains(tag.getNamespace());
    }
}
