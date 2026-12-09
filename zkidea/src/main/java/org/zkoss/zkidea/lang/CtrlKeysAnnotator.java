package org.zkoss.zkidea.lang;

import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;

/**
 * Warns on each invalid token of a ZUL {@code ctrlKeys} value (issue #95); the rules are in
 * {@link CtrlKeysSyntax}.
 */
public class CtrlKeysAnnotator implements Annotator {

    private static final String CTRL_KEYS = "ctrlKeys";

    private static final String ZUL_EXTENSION = "zul";

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!isCtrlKeysValue(element)) {
            return;
        }
        XmlAttributeValue attributeValue = (XmlAttributeValue) element;
        int valueOffset = attributeValue.getValueTextRange().getStartOffset();
        for (CtrlKeysSyntax.Problem problem : CtrlKeysSyntax.check(attributeValue.getValue())) {
            holder.newAnnotation(HighlightSeverity.WARNING, problem.message())
                    .range(new TextRange(problem.start(), problem.end()).shiftRight(valueOffset))
                    .create();
        }
    }

    /**
     * Returns {@code true} when {@code element} is the value of an unprefixed {@code ctrlKeys}
     * attribute on a ZUL tag in a {@code .zul} file. {@code ZulDomUtil.isZKFile} is not enough:
     * it also matches {@code zk.xml} and {@code lang-addon.xml}.
     */
    public static boolean isCtrlKeysValue(PsiElement element) {
        if (!(element instanceof XmlAttributeValue)
                || !(element.getParent() instanceof XmlAttribute attribute)
                || !CTRL_KEYS.equals(attribute.getName())) {
            return false;
        }
        return isZulFile(element.getContainingFile()) && isZulTag(attribute.getParent());
    }

    private static boolean isZulFile(PsiFile file) {
        return file != null && FileUtilRt.extensionEquals(file.getName(), ZUL_EXTENSION);
    }

    /** A tag without any {@code xmlns} has an empty namespace, which is how most ZUL files look. */
    private static boolean isZulTag(XmlTag tag) {
        String namespace = tag == null ? "" : tag.getNamespace();
        return namespace.isEmpty() || ZulSchemaProvider.ZUL_SCHEMA_URL.equals(namespace);
    }
}
