package org.zkoss.zkidea.dom;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.ide.highlighter.XmlFileType;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.PathUtil;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.zkoss.zkidea.dom.ZkSchemaLibraries.EARLY_FL;
import static org.zkoss.zkidea.dom.ZkSchemaLibraries.NEW;
import static org.zkoss.zkidea.dom.ZkSchemaLibraries.OLD;
import static org.zkoss.zkidea.dom.ZkSchemaLibraries.ZHTML;

public class ZkVersionDetectorTest extends BasePlatformTestCase {

    private static final String PAGE = "<zk>\n  <div/>\n</zk>\n";
    private static final String ZUL_VERSION_CLASS = "org/zkoss/zul/Version.class";
    private static final String LANG_DEFINITION = "metainfo/zk/lang.xml";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkSchemaLibraries.allowAccess(getTestRootDisposable());
    }

    public void testLibraryWithManifest_isZk11AndReturnsThatManifest() {
        attach(NEW);

        Optional<VirtualFile> manifest = ZkVersionDetector.findUtilityClassManifest(getModule());

        assertTrue(ZkVersionDetector.isZk11(getModule()));
        assertTrue(manifest.isPresent());
        assertEquals(FileUtil.toSystemIndependentName(ZkSchemaLibraries.dir() + "/" + NEW
                + "/" + ZkVersionDetector.UTILITY_CLASS_MANIFEST_PATH), manifest.get().getPath());
    }

    public void testZk10Library_isNotZk11() {
        attach(OLD);

        assertFalse(ZkVersionDetector.isZk11(getModule()));
        assertEquals(Optional.empty(), ZkVersionDetector.findUtilityClassManifest(getModule()));
    }

    public void testEarlyFlLibraryWithoutManifest_isZk11() {
        attach(EARLY_FL);

        assertTrue(ZkVersionDetector.isZk11(getModule()));
        assertEquals(Optional.empty(), ZkVersionDetector.findUtilityClassManifest(getModule()));
    }

    public void testZhtmlLangDefinitionFirst_doesNotMakeZk10LibraryZk11() {
        attach(ZHTML);
        attach(OLD);

        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testVersionClassWithoutLangDefinition_isNotZk11() throws IOException {
        attachRoot(zulRootWithVersionClass());

        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testLangDefinitionWithoutVersionUid_isNotZk11() throws IOException {
        File root = zulRootWithVersionClass();
        FileUtil.writeToFile(new File(root, LANG_DEFINITION), "<language>\n  <version/>\n</language>\n");
        attachRoot(root);

        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testLangDefinitionRewritten_changesAnswer() throws IOException {
        File root = zulRootWithVersionClass();
        File langDefinition = new File(root, LANG_DEFINITION);
        FileUtil.writeToFile(langDefinition, zulLangDefinition("10.3.1"));
        attachRoot(root);
        assertFalse(ZkVersionDetector.isZk11(getModule()));

        // A different length, so the refresh notices the change within the same second.
        FileUtil.writeToFile(langDefinition, zulLangDefinition("11.0.0.FL.20261028"));
        VfsUtil.markDirtyAndRefresh(false, false, false, langDefinition);

        assertTrue(ZkVersionDetector.isZk11(getModule()));
    }

    public void testDumbMode_stillDetectsZk11() {
        attach(NEW);

        assertTrue(DumbModeTestUtils.computeInDumbModeSynchronously(getProject(),
                () -> ZkVersionDetector.isZk11(getModule())));
    }

    public void testDifferentPaths_eachFindTheirOwnFile() {
        attach(NEW);

        VirtualFile manifest = ZkLibraryFileLocator.find(getModule(), ZkVersionDetector.UTILITY_CLASS_MANIFEST_PATH);
        VirtualFile langDefinition = ZkLibraryFileLocator.find(getModule(), LANG_DEFINITION);

        assertEquals("utility-classes.json", manifest.getName());
        assertEquals("lang.xml", langDefinition.getName());
    }

    public void testNoLibrary_isNotZk11() {
        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    // Issue #65: the full version, for filtering by a property's "since".
    public void testZk10Library_hasItsFullVersion() {
        attach(OLD);

        assertEquals(ZkVersion.parse("10.3.1"), ZkVersionDetector.zkVersion(getModule()));
    }

    public void testFlLibrary_hasItsReleaseNumbers() throws IOException {
        File root = zulRootWithVersionClass();
        FileUtil.writeToFile(new File(root, LANG_DEFINITION), zulLangDefinition("11.0.0.FL.20261028"));
        attachRoot(root);

        assertEquals(ZkVersion.parse("11.0.0"), ZkVersionDetector.zkVersion(getModule()));
    }

    public void testNoLibrary_hasNoVersion() {
        assertEquals(Optional.empty(), ZkVersionDetector.zkVersion(getModule()));
    }

    public void testLangDefinitionWithoutVersionUid_hasNoVersion() throws IOException {
        File root = zulRootWithVersionClass();
        FileUtil.writeToFile(new File(root, LANG_DEFINITION), "<language>\n  <version/>\n</language>\n");
        attachRoot(root);

        assertEquals(Optional.empty(), ZkVersionDetector.zkVersion(getModule()));
    }

    public void testRealZk10Jar_isNotZk11() {
        String jar = PathUtil.getJarPathForClass(org.zkoss.zul.Window.class);
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "zul-10",
                new File(jar).getParent(), new File(jar).getName());

        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testZk11Jar_isZk11() throws IOException {
        File dir = FileUtil.createTempDirectory("zul-11", null, true);
        try (JarOutputStream jar = new JarOutputStream(new FileOutputStream(new File(dir, "zul-11.jar")))) {
            jar.putNextEntry(new JarEntry(ZUL_VERSION_CLASS));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry(LANG_DEFINITION));
            jar.write(zulLangDefinition("11.0.0").getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(dir);
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "zul-11", dir.getPath(), "zul-11.jar");

        assertTrue(ZkVersionDetector.isZk11(getModule()));
    }

    public void testSchemaLookupOnSameModule_doesNotMakeOldLibraryZk11() {
        attach(OLD);
        assertNotNull(ZkLibraryFileLocator.find(getModule(), ZkDomElementDescriptorHolder.FileKind.ZUL_FILE));

        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testSwappingLibrary_changesAnswer() {
        Disposable old = attach(OLD);
        assertFalse(ZkVersionDetector.isZk11(getModule()));

        Disposer.dispose(old);
        Disposable zk11 = attach(NEW);
        assertTrue(ZkVersionDetector.isZk11(getModule()));

        Disposer.dispose(zk11);
        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testDeclaredButMissingLibrary_isNotZk11() throws IOException {
        File root = new File(FileUtil.createTempDirectory("zul-jar", null, true), "zul.jar-contents");
        ZkSchemaLibraries.declareMissing(getTestRootDisposable(), getModule(), root);

        assertFalse(ZkVersionDetector.isZk11(getModule()));
    }

    public void testLibraryRootAppearingLater_becomesZk11() throws IOException {
        File root = new File(FileUtil.createTempDirectory("zul-jar", null, true), "zul.jar-contents");
        ZkSchemaLibraries.declareMissing(getTestRootDisposable(), getModule(), root);
        assertFalse(ZkVersionDetector.isZk11(getModule()));

        FileUtil.copyDir(new File(ZkSchemaLibraries.dir(), NEW), root);
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root);

        assertTrue(ZkVersionDetector.isZk11(getModule()));
    }

    public void testElementInModule_followsItsModule() {
        attach(NEW);
        PsiFile page = myFixture.configureByText("test.zul", PAGE);

        assertTrue(ZkVersionDetector.isZk11(page));
        assertTrue(ZkVersionDetector.isZk11(myFixture.getFile().findElementAt(myFixture.getCaretOffset())));
    }

    public void testElementOutsideAnyModule_isNotZk11() {
        attach(NEW);
        PsiFile detached = PsiFileFactory.getInstance(getProject())
                .createFileFromText("test.zul", XmlFileType.INSTANCE, PAGE);

        assertFalse(ZkVersionDetector.isZk11(detached));
    }

    private static String zulLangDefinition(String versionUid) {
        return "<language>\n  <version>\n    <version-class>org.zkoss.zul.Version</version-class>\n"
                + "    <version-uid>" + versionUid + "</version-uid>\n  </version>\n</language>\n";
    }

    private static File zulRootWithVersionClass() throws IOException {
        File root = FileUtil.createTempDirectory("zul-root", null, true);
        FileUtil.writeToFile(new File(root, ZUL_VERSION_CLASS), "");
        return root;
    }

    private void attachRoot(File root) {
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root);
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "zul-root", root.getParent(), root.getName());
    }

    private Disposable attach(String version) {
        return ZkSchemaLibraries.attach(getTestRootDisposable(), getModule(), version);
    }
}
