package org.zkoss.zkidea.marble;

import com.intellij.ide.highlighter.XmlFileType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.LoggedErrorProcessor;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.zkoss.zkidea.marble.ZulLibraries.MANIFEST;
import static org.zkoss.zkidea.marble.ZulLibraries.ZK10;
import static org.zkoss.zkidea.marble.ZulLibraries.ZK11;

/**
 * Issue #89: the one rule that decides whether a {@code .zul} file gets utility classes, and from
 * which list. One test per row of the rule table in the plan.
 */
public class UtilityClassCatalogsTest extends BasePlatformTestCase {

    private static final String PAGE = "<div sclass=\"<caret>\"/>";
    private static final String MANIFEST_NAMES = "[z-d-flex, z-p-4, z-vstack, z-cq-lg-flex, z-grid-cols-auto]";

    public void testZk11ManifestOnClasspath_projectCatalogInManifestOrder() throws Exception {
        attachZk11(MANIFEST);

        UtilityClassCatalog catalog = catalogAtCaret("test.zul").orElseThrow();

        assertEquals(UtilityClassCatalog.Source.PROJECT_JAR, catalog.source());
        assertTrue(catalog.checksSpelling());
        assertEquals(MANIFEST_NAMES, catalog.byName().keySet().toString());
    }

    public void testManifestFields_areRead() throws Exception {
        attachZk11(MANIFEST);

        UtilityClassCatalog catalog = catalogAtCaret("test.zul").orElseThrow();

        UtilityClass vstack = catalog.byName().get("z-vstack");
        assertEquals("stack", vstack.category());
        assertEquals("margin-top: var(--zk-spacing-3)", vstack.css());
        assertEquals(Optional.of(".z-vstack > * + *"), vstack.selector());
        assertEquals(Optional.of("(min-width: 992px)"), catalog.byName().get("z-cq-lg-flex").media());
        assertEquals(List.of("--zk-cols", "--zk-col-min"), catalog.byName().get("z-grid-cols-auto").inputs());
        assertEquals(Optional.empty(), vstack.media());
        assertEquals(List.of(), vstack.inputs());
    }

    public void testNonZulFiles_noCatalog() throws Exception {
        attachZk11(MANIFEST);

        assertEquals(Optional.empty(), catalogAtCaret("zk.xml"));
        assertEquals(Optional.empty(), catalogAtCaret("lang-addon.xml"));
        assertEquals(Optional.empty(), catalogAtCaret("test.xml"));
    }

    public void testFileOutsideAnyModule_noCatalog() throws Exception {
        attachZk11(MANIFEST);
        PsiFile detached = PsiFileFactory.getInstance(getProject())
                .createFileFromText("test.zul", XmlFileType.INSTANCE, "<div sclass=\"\"/>");

        assertEquals(Optional.empty(), UtilityClassCatalogs.forElement(detached.findElementAt(5)));
    }

    public void testIceblueInWebInfZkXml_noCatalog() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", zkXml("iceblue"));

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testIceblueInZkXmlWithoutXmlns_noCatalog() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", "<zk><library-property>"
                + "<name> org.zkoss.theme.preferred </name><value> iceblue </value></library-property></zk>");

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testZulInsideWebInf_findsZkXmlAbove() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", zkXml("iceblue"));
        PsiFile page = myFixture.addFileToProject("WEB-INF/pages/test.zul", "<div sclass=\"\"/>");

        assertEquals(Optional.empty(), UtilityClassCatalogs.forElement(page.findElementAt(5)));
    }

    public void testIceblueInClasspathZkXml_noCatalog() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("metainfo/zk/zk.xml", zkXml("iceblue_c"));
        PsiFile page = myFixture.addFileToProject("web/pages/test.zul", "<div sclass=\"\"/>");

        assertEquals(Optional.empty(), UtilityClassCatalogs.forElement(page.findElementAt(5)));
    }

    public void testMarbleTheme_projectCatalog() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", zkXml("marble"));

        assertTrue(catalogAtCaret("test.zul").isPresent());
    }

    public void testZkXmlWithoutThemeProperty_projectCatalog() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", "<zk>\n  <system-config/>\n</zk>\n");

        assertTrue(catalogAtCaret("test.zul").isPresent());
    }

    public void testBrokenJson_noCatalogAndOneLogEntry() throws Exception {
        attachZk11("{\"schemaVersion\":1,\"classes\":[{\"name\":");

        List<String> warnings = warningsWhile(() -> {
            assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
            assertEquals(Optional.empty(), catalogAtCaret("other.zul"));
        });

        assertEquals(warnings.toString(), 1, warnings.size());
    }

    public void testManifestReadFailure_isNotCached() {
        FailsOnceManifest manifest = new FailsOnceManifest(MANIFEST);

        List<String> warnings = warningsWhile(() -> assertEquals(Optional.empty(), UtilityClassManifests.load(manifest)));

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue("a jar that could not be read, e.g. while downloading, is read again",
                UtilityClassManifests.load(manifest).isPresent());
    }

    public void testUnknownSchemaVersion_noCatalogNotEvenBundled() throws Exception {
        attachZk11(ZulLibraries.manifestWithSchemaVersion(2, ZulLibraries.entry("z-p-4", "spacing", "padding: 0")));

        List<String> warnings = warningsWhile(() -> assertEquals(Optional.empty(), catalogAtCaret("test.zul")));

        assertEquals(warnings.toString(), 1, warnings.size());
    }

    public void testEntryWithoutCss_noCatalog() throws Exception {
        attachZk11(ZulLibraries.manifest("{\"name\":\"z-p-4\",\"category\":\"spacing\"}"));

        List<String> warnings = warningsWhile(() -> assertEquals(Optional.empty(), catalogAtCaret("test.zul")));

        assertEquals(warnings.toString(), 1, warnings.size());
    }

    public void testOtherMalformedManifests_noCatalogAndOneLogEntryEach() throws Exception {
        List<String> malformed = List.of(
                "",
                "[]",
                "{\"schemaVersion\":1}",
                "{\"classes\":[]}",
                ZulLibraries.manifest("{\"category\":\"spacing\",\"css\":\"padding: 0\"}"),
                ZulLibraries.manifest("{\"name\":\"z-p-0\",\"css\":\"padding: 0\"}"),
                ZulLibraries.manifest("{\"name\":\"z-p-0\",\"category\":\"spacing\",\"css\":\"padding: 0\","
                        + "\"inputs\":[null]}"),
                ZulLibraries.manifest("{\"name\":\"z-p-0\",\"category\":\"spacing\",\"css\":\"padding: 0\","
                        + "\"inputs\":\"--zk-x\"}"),
                ZulLibraries.manifest("null"));
        for (String manifest : malformed) {
            Disposable library = attachZk11(manifest);

            List<String> warnings = warningsWhile(
                    () -> assertEquals(manifest, Optional.empty(), catalogAtCaret("test.zul")));

            assertEquals(manifest + " " + warnings, 1, warnings.size());
            Disposer.dispose(library);
        }
    }

    public void testBlankThemeValue_projectCatalog() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", zkXml(" "));

        assertTrue(catalogAtCaret("test.zul").isPresent());
    }

    public void testZk11WithoutManifest_noCatalog() throws Exception {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), "11.0.0.FL.20260812");

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testZk10_noCatalog() throws Exception {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), ZK10);

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testNoZk_noCatalog() {
        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testDeclaredZk11JarNotOnDisk_bundledCatalogWithoutSpelling() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.missingJar("zul-11.0.0.jar"));

        UtilityClassCatalog catalog = catalogAtCaret("test.zul").orElseThrow();

        assertEquals(UtilityClassCatalog.Source.BUNDLED, catalog.source());
        assertFalse(catalog.checksSpelling());
        assertEquals(492, catalog.byName().size());
        assertTrue(catalog.byName().containsKey("z-p-4"));
    }

    public void testDeclaredZk10JarNotOnDisk_noCatalog() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.missingJar("zul-10.0.0.jar"));

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testZk10JarOnDisk_noCatalog() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.zulJar("zul-10.0.0.jar", ZK10));

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testZk10RootOnDiskAndZk11JarMissing_noCatalog() throws Exception {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), ZK10);
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.missingJar("zul-11.0.0.jar"));

        assertEquals(Optional.empty(), catalogAtCaret("test.zul"));
    }

    public void testSwappingLibrary_followsNewManifest() throws Exception {
        Disposable first = attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-only-a", "layout", "a: 1")));
        assertEquals("[z-only-a]", catalogAtCaret("test.zul").orElseThrow().byName().keySet().toString());

        Disposer.dispose(first);
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-only-b", "layout", "b: 1")));

        assertEquals("[z-only-b]", catalogAtCaret("test.zul").orElseThrow().byName().keySet().toString());
    }

    public void testManifestParsedOnce_sharedByEveryPage() throws Exception {
        attachZk11(MANIFEST);

        UtilityClassCatalog first = catalogAtCaret("first.zul").orElseThrow();
        UtilityClassCatalog second = catalogAtCaret("second.zul").orElseThrow();

        assertSame(first, second);
    }

    public void testManifestRewritten_followsNewContent() throws Exception {
        File root = ZulLibraries.zulRoot(ZK11);
        ZulLibraries.writeManifest(root, ZulLibraries.manifest(ZulLibraries.entry("z-only-a", "layout", "a: 1")));
        ZulLibraries.attach(getTestRootDisposable(), getModule(), root);
        assertEquals("[z-only-a]", catalogAtCaret("test.zul").orElseThrow().byName().keySet().toString());

        ZulLibraries.writeManifest(root, ZulLibraries.manifest(ZulLibraries.entry("z-only-bb", "layout", "b: 1")));

        assertEquals("[z-only-bb]", catalogAtCaret("test.zul").orElseThrow().byName().keySet().toString());
    }

    public void testDumbMode_stillDecides() throws Exception {
        attachZk11(MANIFEST);
        myFixture.configureByText("test.zul", PAGE);
        PsiElement atCaret = myFixture.getFile().findElementAt(myFixture.getCaretOffset());

        Optional<UtilityClassCatalog> catalog = DumbModeTestUtils.computeInDumbModeSynchronously(getProject(),
                () -> UtilityClassCatalogs.forElement(atCaret));

        assertTrue(catalog.isPresent());
    }

    private Disposable attachZk11(String manifest) throws Exception {
        return ZulLibraries.attachZk11(getTestRootDisposable(), getModule(), manifest);
    }

    private Optional<UtilityClassCatalog> catalogAtCaret(String fileName) {
        myFixture.configureByText(fileName, PAGE);
        return UtilityClassCatalogs.forElement(myFixture.getFile().findElementAt(myFixture.getCaretOffset()));
    }

    static String zkXml(String theme) {
        return "<zk xmlns=\"http://www.zkoss.org/2005/zk/config\">\n  <library-property>\n"
                + "    <name>org.zkoss.theme.preferred</name>\n"
                + "    <value>" + theme + "</value>\n  </library-property>\n</zk>\n";
    }

    /** The warnings this package logs while {@code action} runs, which are kept out of the test log. */
    private static List<String> warningsWhile(Runnable action) {
        List<String> warnings = new ArrayList<>();
        LoggedErrorProcessor.executeWith(new LoggedErrorProcessor() {
            @Override
            public boolean processWarn(@NotNull String category, @NotNull String message, @Nullable Throwable t) {
                if (!category.contains(UtilityClassCatalogs.class.getPackageName())) {
                    return super.processWarn(category, message, t);
                }
                warnings.add(message);
                return false;
            }
        }, action::run);
        return warnings;
    }

    /** A manifest whose first read fails, as one in a jar still being written can, then succeeds. */
    private static final class FailsOnceManifest extends LightVirtualFile {

        private final byte[] bytes;
        private boolean failed;

        FailsOnceManifest(String json) {
            super("utility-classes.json", json);
            bytes = json.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public long getLength() {
            return bytes.length;
        }

        @Override
        public byte @NotNull [] contentsToByteArray() throws IOException {
            failIfFirstRead();
            return super.contentsToByteArray();
        }

        @Override
        public @NotNull InputStream getInputStream() throws IOException {
            failIfFirstRead();
            return super.getInputStream();
        }

        private void failIfFirstRead() throws IOException {
            if (!failed) {
                failed = true;
                throw new IOException("truncated jar entry");
            }
        }
    }
}
