package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

/**
 * Fixture tests for the listeners a ZUL page declares itself, without Java (issue #97 step 1):
 * event attributes (S1), {@code <attribute>} elements (S3) and client listeners (S8).
 */
public class EventListenerCollectorTest extends BasePlatformTestCase {

    public void testEventAttributeTargetsTheAttribute() {
        configure("<window>\n" +
                  "    <button id=\"save\" onClick=\"doSave()\"/>\n" +
                  "</window>\n");

        XmlTag button = tag("save");
        ListenerEntry entry = single(button);

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.EVENT_ATTRIBUTE, entry.source());
        assertSame(button.getAttribute("onClick"), entry.target());
        assertTrue(entry.determined());
    }

    public void testAttributeElementTargetsTheAttributeTag() {
        configure("<window>\n" +
                  "    <button id=\"save\">\n" +
                  "        <attribute name=\"onClick\">doSave();</attribute>\n" +
                  "    </button>\n" +
                  "</window>\n");

        XmlTag button = tag("save");
        ListenerEntry entry = single(button);

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.ATTRIBUTE_ELEMENT, entry.source());
        assertSame(button.findFirstSubTag("attribute"), entry.target());
    }

    public void testAttributeElementThatSetsAPropertyIsNoListener() {
        configure("<window>\n" +
                  "    <button id=\"save\">\n" +
                  "        <attribute name=\"label\">Save</attribute>\n" +
                  "    </button>\n" +
                  "</window>\n");

        assertEmpty(entries(tag("save")));
    }

    public void testClientNamespaceAttributeIsClientListenerWithoutTarget() {
        configure("<window xmlns:w=\"client\">\n" +
                  "    <button id=\"save\" w:onClick=\"this.setLabel('x')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("save"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.CLIENT, entry.source());
        assertNull(entry.target());
    }

    public void testFullClientNamespaceUriIsClientListener() {
        configure("<window xmlns:w=\"http://www.zkoss.org/2005/zk/client\">\n" +
                  "    <button id=\"save\" w:onClick=\"this.setLabel('x')\"/>\n" +
                  "</window>\n");

        assertEquals(ListenerSource.CLIENT, single(tag("save")).source());
    }

    public void testClientAttributeNamespaceIsNoListener() {
        configure("<window xmlns:ca=\"client/attribute\">\n" +
                  "    <button id=\"save\" ca:onClick=\"alert('x')\"/>\n" +
                  "</window>\n");

        assertEmpty(entries(tag("save")));
    }

    public void testAttributeElementInClientNamespaceIsClientListener() {
        configure("<window xmlns:w=\"client\">\n" +
                  "    <button id=\"save\">\n" +
                  "        <attribute w:name=\"onClick\">this.setLabel('x');</attribute>\n" +
                  "    </button>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("save"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.CLIENT, entry.source());
        assertNull(entry.target());
    }

    public void testLowerCaseEventNameIsNoListener() {
        configure("<window>\n" +
                  "    <button id=\"save\" onclick=\"doSave()\" on=\"x\"/>\n" +
                  "</window>\n");

        assertEmpty(entries(tag("save")));
    }

    public void testNonComponentTagsGetNoEntries() {
        configure("<zk onClick=\"a()\">\n" +
                  "    <zscript onClick=\"b()\">int x;</zscript>\n" +
                  "    <listbox id=\"list\">\n" +
                  "        <template name=\"model\" onClick=\"c()\">\n" +
                  "            <listitem onClick=\"d()\"/>\n" +
                  "        </template>\n" +
                  "    </listbox>\n" +
                  "</zk>\n");

        assertEmpty(entries(tagNamed("zk")));
        assertEmpty(entries(tagNamed("zscript")));
        assertEmpty(entries(tagNamed("template")));
        assertEquals("a component inside a template still declares its own listener",
                1, entries(tagNamed("listitem")).size());
    }

    public void testTagWithoutListenerHasNoEntry() {
        configure("<window>\n" +
                  "    <label id=\"name\" value=\"x\"/>\n" +
                  "    <button id=\"save\" onClick=\"doSave()\"/>\n" +
                  "</window>\n");

        assertEmpty(entries(tag("name")));
        assertFalse(model().entriesByTag().containsKey(tag("name")));
        assertEquals(List.of(tag("save")), List.copyOf(model().entriesByTag().keySet()));
    }

    public void testEveryListenerOfATagIsListedInOrder() {
        configure("<window xmlns:w=\"client\">\n" +
                  "    <button id=\"save\" onClick=\"doSave()\" w:onFocus=\"x()\">\n" +
                  "        <attribute name=\"onDoubleClick\">doIt();</attribute>\n" +
                  "    </button>\n" +
                  "</window>\n");

        List<ListenerSource> sources =
                entries(tag("save")).stream().map(ListenerEntry::source).toList();

        assertEquals(List.of(ListenerSource.EVENT_ATTRIBUTE, ListenerSource.CLIENT,
                ListenerSource.ATTRIBUTE_ELEMENT), sources);
    }

    public void testZkXmlHasNoModel() {
        PsiFile file = myFixture.configureByText("zk.xml",
                "<zk>\n" +
                "    <button onClick=\"doSave()\"/>\n" +
                "</zk>\n");

        assertFalse(ZulPages.isZulPage(file));
        assertEmpty(ZulListenerModel.of((XmlFile) file).entriesByTag().keySet());
    }

    public void testZulFileIsZulPage() {
        PsiFile file = myFixture.configureByText("page.zul", "<window/>");

        assertTrue(ZulPages.isZulPage(file));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void configure(String zul) {
        myFixture.configureByText("page.zul", zul);
    }

    private ZulListenerModel model() {
        return ZulListenerModel.of((XmlFile) myFixture.getFile());
    }

    private List<ListenerEntry> entries(XmlTag tag) {
        return model().entriesOf(tag);
    }

    private ListenerEntry single(XmlTag tag) {
        List<ListenerEntry> entries = entries(tag);
        assertEquals("expected one listener on <" + tag.getName() + ">, got " + entries,
                1, entries.size());
        return entries.get(0);
    }

    private XmlTag tag(String id) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no tag with id " + id));
    }

    private XmlTag tagNamed(String localName) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> localName.equals(tag.getLocalName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no <" + localName + "> tag"));
    }
}
