package org.zkoss.zkidea.listener;

import java.util.Optional;

import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

/**
 * Fixture tests for the ZK ID spaces of a ZUL page (issue #97 step 3, design rules R1–R4):
 * which tags own a space, which tags are fellows of which space, and which subtrees hold
 * content that only exists at run time.
 */
public class IdSpaceIndexTest extends BasePlatformTestCase {

    private IdSpaceIndex index;

    public void testWindowOwnsItsSpaceAndIsAFellowOfTheParentSpace() {
        configure("<vlayout id=\"top\">\n" +
                  "    <window id=\"win\">\n" +
                  "        <button id=\"inner\"/>\n" +
                  "    </window>\n" +
                  "</vlayout>\n");

        IdSpaceIndex.Space own = index.spaceOf(tag("win"));
        IdSpaceIndex.Space page = index.spaceOf(tag("top"));

        assertEquals(Optional.of(tag("win")), own.owner());
        assertEquals(Optional.of(tag("win")), own.fellow("win"));
        assertEquals(Optional.of(tag("win")), page.fellow("win"));
        assertEquals(Optional.of(page), own.parent());
        assertSame(own, index.spaceOf(tag("inner")));
        assertEquals("a fellow of a nested space is not in the outer space",
                Optional.empty(), page.fellow("inner"));
    }

    public void testIdspaceAndIncludeOwnASpace() {
        configure("<vlayout>\n" +
                  "    <idspace id=\"ids\"/>\n" +
                  "    <include id=\"inc\" src=\"other.zul\"/>\n" +
                  "</vlayout>\n");

        assertEquals(Optional.of(tag("ids")), index.spaceOf(tag("ids")).owner());
        assertEquals(Optional.of(tag("inc")), index.spaceOf(tag("inc")).owner());
    }

    public void testPanelAndDivDoNotOwnASpace() {
        configure("<window id=\"win\">\n" +
                  "    <panel id=\"pnl\">\n" +
                  "        <panelchildren>\n" +
                  "            <div id=\"box\">\n" +
                  "                <button id=\"btn\"/>\n" +
                  "            </div>\n" +
                  "        </panelchildren>\n" +
                  "    </panel>\n" +
                  "</window>\n");

        IdSpaceIndex.Space window = index.spaceOf(tag("win"));

        assertSame(window, index.spaceOf(tag("pnl")));
        assertSame(window, index.spaceOf(tag("box")));
        assertEquals(Optional.of(tag("btn")), window.fellow("btn"));
    }

    public void testMacroComponentOwnsASpaceUnlessInline() {
        configure("<?page title=\"Macros\"?>\n" +
                  "<?component name=\"address\" macroURI=\"address.zul\"?>\n" +
                  "<?component name=\"note\" macroURI=\"note.zul\" inline=\"true\"?>\n" +
                  "<vlayout id=\"top\">\n" +
                  "    <address id=\"addr\"/>\n" +
                  "    <note id=\"nt\"/>\n" +
                  "</vlayout>\n");

        assertEquals(Optional.of(tag("addr")), index.spaceOf(tag("addr")).owner());
        assertSame(index.spaceOf(tag("top")), index.spaceOf(tag("nt")));
    }

    public void testComponentExtendingAnOwnerOwnsASpace() {
        configure("<?component name=\"dialog\" extends=\"window\" border=\"normal\"?>\n" +
                  "<?component name=\"box\" extends=\"div\"?>\n" +
                  "<vlayout>\n" +
                  "    <dialog id=\"dlg\"/>\n" +
                  "    <box id=\"bx\"/>\n" +
                  "</vlayout>\n");

        assertEquals(Optional.of(tag("dlg")), index.spaceOf(tag("dlg")).owner());
        assertEquals(Optional.empty(), index.spaceOf(tag("bx")).owner());
    }

    public void testWithoutOwnerThePageIsTheSpace() {
        configure("<zk>\n" +
                  "    <div id=\"a\">\n" +
                  "        <button id=\"b\"/>\n" +
                  "    </div>\n" +
                  "    <div id=\"c\"/>\n" +
                  "</zk>\n");

        IdSpaceIndex.Space page = index.spaceOf(tag("b"));

        assertEquals(Optional.empty(), page.owner());
        assertEquals(Optional.empty(), page.parent());
        assertSame(page, index.spaceOf(tag("c")));
        assertEquals(Optional.of(tag("a")), page.fellow("a"));
        assertEquals(Optional.of(tag("b")), page.fellow("b"));
    }

    public void testIdWithExpressionIsNotAFellow() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"${name}\" label=\"el\"/>\n" +
                  "    <button id=\"@load(vm.id)\" label=\"binding\"/>\n" +
                  "</window>\n");

        IdSpaceIndex.Space window = index.spaceOf(tag("win"));

        assertEquals(Optional.empty(), window.fellow("${name}"));
        assertEquals(Optional.empty(), window.fellow("@load(vm.id)"));
    }

    public void testTagsInsideTemplateAreNotFellows() {
        configure("<window id=\"win\">\n" +
                  "    <listbox id=\"list\">\n" +
                  "        <template name=\"model\">\n" +
                  "            <listitem id=\"row\"/>\n" +
                  "        </template>\n" +
                  "    </listbox>\n" +
                  "</window>\n");

        assertEquals(Optional.empty(), index.spaceOf(tag("win")).fellow("row"));
    }

    public void testFulfillMakesItsSubtreeDynamic() {
        configure("<vlayout id=\"top\">\n" +
                  "    <groupbox id=\"lazy\" fulfill=\"onOpen\"><button/></groupbox>\n" +
                  "    <div id=\"static\"><button/></div>\n" +
                  "</vlayout>\n");

        assertTrue(index.hasDynamicContent(tag("lazy")));
        assertTrue(index.hasDynamicContent(tag("top")));
        assertFalse(index.hasDynamicContent(tag("static")));
    }

    public void testTemplateIncludeMacroAndApplyTemplateMakeSubtreesDynamic() {
        configure("<?component name=\"address\" macroURI=\"address.zul\" inline=\"true\"?>\n" +
                  "<vlayout id=\"top\">\n" +
                  "    <div id=\"withTemplate\">\n" +
                  "        <listbox><template name=\"model\"><listitem/></template></listbox>\n" +
                  "    </div>\n" +
                  "    <div id=\"withInclude\"><include src=\"a.zul\"/></div>\n" +
                  "    <div id=\"withMacro\"><address/></div>\n" +
                  "    <div id=\"withApply\"><apply templateURI=\"b.zul\"/></div>\n" +
                  "    <div id=\"static\"><button/></div>\n" +
                  "</vlayout>\n");

        assertTrue(index.hasDynamicContent(tag("withTemplate")));
        assertTrue(index.hasDynamicContent(tag("withInclude")));
        assertTrue(index.hasDynamicContent(tag("withMacro")));
        assertTrue(index.hasDynamicContent(tag("withApply")));
        assertTrue(index.hasDynamicContent(tag("top")));
        assertFalse(index.hasDynamicContent(tag("static")));
    }

    public void testChainLookupSearchesTheOwnSpaceThenTheOuterSpaces() {
        configure("<window id=\"outer\">\n" +
                  "    <button id=\"shared\" label=\"outer\"/>\n" +
                  "    <button id=\"onlyOuter\"/>\n" +
                  "    <window id=\"inner\">\n" +
                  "        <button id=\"shared\" label=\"inner\"/>\n" +
                  "        <button id=\"start\"/>\n" +
                  "    </window>\n" +
                  "</window>\n");

        IdSpaceIndex.Space inner = index.spaceOf(tag("start"));

        assertEquals(Optional.of(tag("onlyOuter")), inner.findInChain("onlyOuter"));
        assertEquals("inner", inner.findInChain("shared").orElseThrow().getAttributeValue("label"));
        assertEquals(Optional.empty(), inner.findInChain("missing"));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void configure(String zul) {
        myFixture.configureByText("page.zul", zul);
        index = IdSpaceIndex.of((XmlFile) myFixture.getFile());
    }

    /** The first tag with this id, in document order. */
    private XmlTag tag(String id) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no tag with id " + id));
    }
}
