package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Issue #1: MVVM annotation completion must be offered only for attributes of ZUL tags,
 * and ignored for tags (or attributes) that belong to another namespace.
 */
public class MVVMAnnotationNamespaceCompletionTest extends BasePlatformTestCase {

    private static final String INIT_ANNOTATION = "@init()";

    public void testZulTagWithoutNamespace_offersMvvmAnnotations() {
        assertTrue(offersInitAnnotation(
                "<window viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <label value=\"<caret>\"/>\n" +
                "</window>\n"));
    }

    public void testZulTagWithZulNamespace_offersMvvmAnnotations() {
        assertTrue(offersInitAnnotation(
                "<window xmlns=\"http://www.zkoss.org/2005/zul\" viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <label value=\"<caret>\"/>\n" +
                "</window>\n"));
    }

    public void testZulTagWithShorthandNamespace_offersMvvmAnnotations() {
        assertTrue(offersInitAnnotation(
                "<zk xmlns=\"zul\"><window viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <label value=\"<caret>\"/>\n" +
                "</window></zk>\n"));
    }

    public void testZulTagWithPrefixedShorthandNamespace_offersMvvmAnnotations() {
        assertTrue(offersInitAnnotation(
                "<zk xmlns:z=\"zul\"><z:window viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <z:label value=\"@<caret>\"/>\n" +
                "</z:window></zk>\n"));
    }

    public void testNativeTag_ignoresMvvmAnnotations() {
        assertFalse(offersInitAnnotation(
                "<window viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <n:div xmlns:n=\"native\" title=\"<caret>\"/>\n" +
                "</window>\n"));
    }

    public void testForeignNamespaceTag_ignoresMvvmAnnotations() {
        assertFalse(offersInitAnnotation(
                "<window viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <foo:bar xmlns:foo=\"http://example.com/foo\" title=\"<caret>\"/>\n" +
                "</window>\n"));
    }

    public void testClientNamespacedAttributeOnZulTag_ignoresMvvmAnnotations() {
        assertFalse(offersInitAnnotation(
                "<window viewModel=\"@id('vm') @init('x.VM')\">\n" +
                "  <button xmlns:w=\"client\" w:onClick=\"<caret>\"/>\n" +
                "</window>\n"));
    }

    private boolean offersInitAnnotation(String zul) {
        myFixture.configureByText("test.zul", zul);
        myFixture.completeBasic();
        return lookupStrings().contains(INIT_ANNOTATION);
    }

    private List<String> lookupStrings() {
        LookupElement[] elements = myFixture.getLookupElements();
        if (elements == null) {
            return Collections.emptyList();
        }
        return Arrays.stream(elements).map(LookupElement::getLookupString).collect(Collectors.toList());
    }
}
