package org.zkoss.zkidea.dom;

import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

/**
 * Issue #112: {@link ZulDomUtil#isZulTag} decides from the namespace IntelliJ resolves for a real
 * tag whether it is a ZUL tag.
 */
public class ZulTagNamespaceTest extends BasePlatformTestCase {

    public void testNoNamespace_isZul() {
        assertTrue(isZulTagAtCaret("<window><la<caret>bel/></window>"));
    }

    public void testZulNamespaceUrl_isZul() {
        assertTrue(isZulTagAtCaret(
                "<window xmlns=\"http://www.zkoss.org/2005/zul\"><la<caret>bel/></window>"));
    }

    public void testZulShorthandNamespace_isZul() {
        assertTrue(isZulTagAtCaret("<window xmlns=\"zul\"><la<caret>bel/></window>"));
    }

    public void testPrefixedZulShorthandNamespace_isZul() {
        assertTrue(isZulTagAtCaret("<zk xmlns:z=\"zul\"><z:la<caret>bel/></zk>"));
    }

    public void testNativeNamespace_isNotZul() {
        assertFalse(isZulTagAtCaret("<zk xmlns:n=\"native\"><n:d<caret>iv/></zk>"));
    }

    public void testForeignNamespace_isNotZul() {
        assertFalse(isZulTagAtCaret(
                "<zk xmlns:foo=\"http://example.com/foo\"><foo:b<caret>ar/></zk>"));
    }

    private boolean isZulTagAtCaret(String zul) {
        myFixture.configureByText("test.zul", zul);
        XmlTag tag = PsiTreeUtil.getParentOfType(
                myFixture.getFile().findElementAt(myFixture.getCaretOffset()), XmlTag.class);
        assertNotNull("no tag at the caret", tag);
        return ZulDomUtil.isZulTag(tag);
    }
}
