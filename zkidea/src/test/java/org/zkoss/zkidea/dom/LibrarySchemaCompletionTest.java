package org.zkoss.zkidea.dom;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.javaee.ExternalResourceManagerExImpl;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.PathUtil;
import com.intellij.xml.impl.schema.XmlNSDescriptorImpl;
import org.zkoss.zkidea.lang.ZulSchemaProvider;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.zkoss.zkidea.dom.ZkSchemaLibraries.NEW;
import static org.zkoss.zkidea.dom.ZkSchemaLibraries.OLD;

/**
 * Issue #96: a {@code .zul} file or {@code zk.xml} is completed and checked against the schema in
 * the ZK jar on its module's classpath, and against the bundled schema only when there is none.
 * Runs the real completion and highlighting pipelines.
 */
public class LibrarySchemaCompletionTest extends BasePlatformTestCase {

    private static final String ZK_WITH_CARET = "<zk>\n  <<caret>\n</zk>\n";
    private static final String CODEEDITOR_LANGUAGE_WITH_CARET =
            "<zk>\n  <codeeditor language=\"<caret>\"/>\n</zk>\n";
    private static final String ZUL_NAMESPACE_WITH_CARET =
            "<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n  <<caret>\n</zk>\n";
    private static final String ZUL_NAMESPACE_WITH_CODEEDITOR =
            "<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n  <codeeditor/>\n</zk>\n";
    private static final String ZUL_SCHEMA_LOCATION_WITH_CODEEDITOR =
            "<zk xmlns=\"http://www.zkoss.org/2005/zul\"\n"
                    + "    xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                    + "    xsi:schemaLocation=\"http://www.zkoss.org/2005/zul https://www.zkoss.org/2005/zul/zul.xsd\">\n"
                    + "  <codeeditor/>\n</zk>\n";
    private static final String SYSTEM_CONFIG_WITH_CARET =
            "<zk>\n  <system-config>\n    <<caret>\n  </system-config>\n</zk>\n";
    private static final String SYSTEM_CONFIG_WITH_CSP =
            "<zk>\n  <system-config>\n    <csp-enabled>true</csp-enabled>\n  </system-config>\n</zk>\n";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkSchemaLibraries.allowAccess(getTestRootDisposable());
    }

    // AC-1
    public void testOldLibrary_completionOmitsNewerComponents() {
        attach(OLD);

        List<String> names = completionsIn("test.zul", ZK_WITH_CARET);

        assertContainsElements(names, "window", "button");
        assertDoesntContain(names, "codeeditor");
    }

    // AC-2. Without an xmlns no unknown tag is reported at all, even with the bundled schema:
    // zul.xsd's xs:any namespace="##other" admits every no-namespace tag. So the newer component
    // must just lose its schema, like any unknown tag; the reported case is covered with a
    // declared namespace below.
    public void testOldLibrary_newerComponentHasNoSchemaAttributes() {
        attach(OLD);

        List<String> values = completionsIn("test.zul", CODEEDITOR_LANGUAGE_WITH_CARET);

        assertDoesntContain(values, "java");
    }

    // AC-3: listbox is in the bundled schema but not in the library's.
    public void testNewLibrary_completionFollowsLibrary() {
        attach(NEW);

        List<String> names = completionsIn("test.zul", ZK_WITH_CARET);

        assertContainsElements(names, "codeeditor", "window");
        assertDoesntContain(names, "listbox");
    }

    // A declared default namespace resolves through the platform's schema lookup, not only
    // through ZkDomElementDescriptorProvider; it must still end at the library's schema.
    public void testDeclaredNamespace_oldLibrary_completionOmitsNewerComponents() {
        attach(OLD);

        List<String> names = completionsIn("test.zul", ZUL_NAMESPACE_WITH_CARET);

        assertContainsElements(names, "window", "button");
        assertDoesntContain(names, "codeeditor");
    }

    public void testDeclaredNamespace_oldLibrary_reportsNewerComponent() {
        attach(OLD);

        myFixture.configureByText("test.zul", ZUL_NAMESPACE_WITH_CODEEDITOR);

        assertErrorMentions("codeeditor");
    }

    // Same rule when the schema is named by its location instead of only by the namespace.
    public void testSchemaLocation_oldLibrary_reportsNewerComponent() {
        attach(OLD);

        myFixture.configureByText("test.zul", ZUL_SCHEMA_LOCATION_WITH_CODEEDITOR);

        assertErrorMentions("codeeditor");
    }

    // AC-3
    public void testDeclaredNamespace_newLibrary_acceptsNewerComponent() {
        attach(NEW);

        myFixture.configureByText("test.zul", ZUL_NAMESPACE_WITH_CODEEDITOR);

        assertEquals(List.of(), errorDescriptions());
    }

    // AC-4
    public void testZkConfig_oldLibrary_omitsAndReportsCspElements() {
        attach(OLD);

        List<String> names = completionsIn("zk.xml", SYSTEM_CONFIG_WITH_CARET);
        assertContainsElements(names, "au-writer-class");
        assertDoesntContain(names, "csp-enabled");

        myFixture.configureByText("zk.xml", SYSTEM_CONFIG_WITH_CSP);
        assertErrorMentions("csp-enabled");
    }

    // AC-4
    public void testZkConfig_newLibrary_offersAndAcceptsCspElements() {
        attach(NEW);

        List<String> names = completionsIn("zk.xml", SYSTEM_CONFIG_WITH_CARET);
        assertContainsElements(names, "csp-enabled", "au-writer-class");

        myFixture.configureByText("zk.xml", SYSTEM_CONFIG_WITH_CSP);
        assertEquals(List.of(), errorDescriptions());
    }

    // AC-6: the same open file follows a dependency change without being reopened.
    public void testSwappingLibrary_changesHighlightingOfOpenFile() {
        Disposable old = attach(OLD);
        myFixture.configureByText("test.zul", ZUL_NAMESPACE_WITH_CODEEDITOR);
        assertErrorMentions("codeeditor");

        Disposer.dispose(old);
        attach(NEW);

        assertEquals(List.of(), errorDescriptions());
    }

    // AC-6
    public void testSwappingLibrary_changesCompletionOfOpenFile() {
        Disposable old = attach(OLD);
        assertDoesntContain(completionsIn("test.zul", ZK_WITH_CARET), "codeeditor");

        Disposer.dispose(old);
        attach(NEW);

        assertContainsElements(completeAgain(), "codeeditor");
    }

    // AC-7: unchanged behaviour, guards the fallback.
    public void testNoLibrary_usesBundledSchema() {
        List<String> names = completionsIn("test.zul", ZK_WITH_CARET);

        assertContainsElements(names, "codeeditor", "listbox");
    }

    // AC-8, the part a headless test can show: once the declared root appears on disk, the
    // module's library schema replaces the bundled one. A real Maven download is not simulated.
    public void testLibraryRootAppearingLater_replacesBundledSchema() throws IOException {
        File root = new File(FileUtil.createTempDirectory("zul-jar", null, true), "zul.jar-contents");
        ZkSchemaLibraries.declareMissing(getTestRootDisposable(), getModule(), root);
        assertContainsElements(completionsIn("test.zul", ZK_WITH_CARET), "codeeditor", "listbox");

        FileUtil.copyDir(new File(ZkSchemaLibraries.dir(), OLD), root);
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root);

        assertDoesntContain(completeAgain(), "codeeditor");
    }

    // AC-1 with a real zul jar (jar:// root, ZK 10.0, from the test classpath).
    public void testRealZk10Jar_completionFollowsJarSchema() {
        String jar = PathUtil.getJarPathForClass(org.zkoss.zul.Window.class);
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "zul-10",
                new File(jar).getParent(), new File(jar).getName());

        List<String> names = completionsIn("test.zul", ZK_WITH_CARET);

        assertContainsElements(names, "listbox", "window");
        assertDoesntContain(names, "codeeditor");
    }

    // AC-7 with a declared namespace: no standard resource maps it any more, the fallback must.
    public void testNoLibrary_declaredNamespaceUsesBundledSchema() {
        assertContainsElements(completionsIn("test.zul", ZUL_NAMESPACE_WITH_CARET), "codeeditor", "listbox");

        myFixture.configureByText("test.zul",
                "<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n  <window/>\n  <foobar/>\n</zk>\n");
        assertEquals(List.of("Element foobar is not allowed here"), errorDescriptions());
    }

    // A zk.xml under another name is recognised by its namespace only.
    public void testNoLibrary_customNamedConfigUsesBundledSchema() {
        myFixture.configureByText("my-config.xml",
                "<zk xmlns=\"http://www.zkoss.org/2005/zk/config\">\n"
                        + "  <system-config><csp-enabled>true</csp-enabled></system-config>\n"
                        + "  <foobar/>\n</zk>\n");

        assertEquals(List.of("Element foobar is not allowed here"), errorDescriptions());
    }

    // AC-9: a location registered for the remote schema URL (what the startup download does)
    // must not override the library's schema.
    public void testRegisteredRemoteLocation_doesNotOverrideLibrary() {
        attach(OLD);
        ExternalResourceManagerExImpl.registerResourceTemporarily(ZulSchemaProvider.ZUL_PROJECT_SCHEMA_URL,
                "file:" + ZkSchemaLibraries.schemaPath(NEW, "zul.xsd"), getTestRootDisposable());

        List<String> names = completionsIn("test.zul", ZK_WITH_CARET);

        assertDoesntContain(names, "codeeditor");
    }

    // Editing the .zul must not parse the schema again.
    public void testEditingFile_reusesParsedLibrarySchema() {
        attach(NEW);
        PsiFile file = myFixture.configureByText("test.zul", ZK_WITH_CARET);
        XmlNSDescriptorImpl before = schemaDescriptorOf(file);

        myFixture.type("div/>");
        myFixture.doHighlighting();

        assertNotNull(before);
        assertSame(before, schemaDescriptorOf(myFixture.getFile()));
    }

    public void testEditingFile_reusesParsedBundledSchema() {
        PsiFile file = myFixture.configureByText("test.zul", ZK_WITH_CARET);
        XmlNSDescriptorImpl before = schemaDescriptorOf(file);

        myFixture.type("div/>");
        myFixture.doHighlighting();

        assertNotNull(before);
        assertSame(before, schemaDescriptorOf(myFixture.getFile()));
    }

    private Disposable attach(String version) {
        return ZkSchemaLibraries.attach(getTestRootDisposable(), getModule(), version);
    }

    private XmlNSDescriptorImpl schemaDescriptorOf(PsiFile file) {
        return ZkDomElementDescriptorHolder.getInstance(getProject())
                .getSchemaDescriptor(file, ZkDomElementDescriptorHolder.FileKind.ZUL_FILE);
    }

    private List<String> completionsIn(String fileName, String text) {
        myFixture.configureByText(fileName, text);
        return completeAgain();
    }

    private List<String> completeAgain() {
        LookupManager.getInstance(getProject()).hideActiveLookup();
        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull("expected a completion popup, not one auto-inserted item", elements);
        return Arrays.stream(elements)
                .map(LookupElement::getLookupString)
                .collect(Collectors.toList());
    }

    private void assertErrorMentions(String name) {
        List<String> errors = errorDescriptions();
        assertTrue("expected an error naming " + name + ", got " + errors,
                errors.stream().anyMatch(description -> description.contains(name)));
    }

    private List<String> errorDescriptions() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
                .map(HighlightInfo::getDescription)
                .collect(Collectors.toList());
    }
}
