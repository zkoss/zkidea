package org.zkoss.zkidea.marble;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.LibraryOrderEntry;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.roots.OrderEntry;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.testFramework.PsiTestUtil;
import org.zkoss.zkidea.dom.ZkVersionDetector;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/**
 * Stand-ins for {@code zul} jars (issue #89), built in a fresh temporary directory per call so each
 * test owns its manifest and no persisted VFS state hides it. A root holds what
 * {@link ZkVersionDetector} reads ({@code org/zkoss/zul/Version.class} and the version in
 * {@code metainfo/zk/lang.xml}) plus, optionally, the utility-class manifest.
 */
public final class ZulLibraries {

    static final String ZK11 = "11.0.0";
    static final String ZK10 = "10.3.1";

    private static final String ZUL_VERSION_CLASS = "org/zkoss/zul/Version.class";
    private static final String LANG_DEFINITION = "metainfo/zk/lang.xml";

    /** The classes most tests complete or check, with every optional field used once. */
    static final String MANIFEST = manifest(
            entry("z-d-flex", "layout", "display: flex"),
            entry("z-p-4", "spacing", "padding: var(--zk-spacing-4)"),
            "{\"name\":\"z-vstack\",\"category\":\"stack\",\"css\":\"margin-top: var(--zk-spacing-3)\","
                    + "\"selector\":\".z-vstack > * + *\"}",
            "{\"name\":\"z-cq-lg-flex\",\"category\":\"layout\",\"css\":\"display: flex\","
                    + "\"media\":\"(min-width: 992px)\"}",
            "{\"name\":\"z-grid-cols-auto\",\"category\":\"layout\","
                    + "\"css\":\"grid-template-columns: auto\",\"inputs\":[\"--zk-cols\",\"--zk-col-min\"]}");

    private ZulLibraries() {
    }

    static String manifest(String... entries) {
        return manifestWithSchemaVersion(1, entries);
    }

    static String manifestWithSchemaVersion(int schemaVersion, String... entries) {
        return "{\"schemaVersion\":" + schemaVersion + ",\"theme\":\"marble\",\"module\":\"zul\","
                + "\"generatedBy\":\"test\",\"sources\":[],\"classes\":[" + String.join(",", entries) + "]}";
    }

    static String entry(String name, String category, String css) {
        return "{\"name\":\"" + name + "\",\"category\":\"" + category + "\",\"css\":\"" + css + "\"}";
    }

    /** Attaches a ZK 11 {@code zul} root with {@code manifest} until {@code parent} is disposed. */
    static Disposable attachZk11(Disposable parent, Module module, String manifest) throws IOException {
        File root = zulRoot(ZK11);
        writeManifest(root, manifest);
        return attach(parent, module, root);
    }

    /** Attaches a {@code zul} root of {@code versionUid} without a manifest. */
    public static Disposable attachWithoutManifest(Disposable parent, Module module, String versionUid)
            throws IOException {
        return attach(parent, module, zulRoot(versionUid));
    }

    static File zulRoot(String versionUid) throws IOException {
        File root = FileUtil.createTempDirectory("zul-root", null, true);
        FileUtil.writeToFile(new File(root, ZUL_VERSION_CLASS), "");
        FileUtil.writeToFile(new File(root, LANG_DEFINITION), langDefinition(versionUid));
        return root;
    }

    static void writeManifest(File root, String manifest) throws IOException {
        File file = new File(root, ZkVersionDetector.UTILITY_CLASS_MANIFEST_PATH);
        FileUtil.writeToFile(file, manifest);
        // A different length within the same second would otherwise go unnoticed by the refresh.
        VfsUtil.markDirtyAndRefresh(false, true, true, root);
    }

    static Disposable attach(Disposable parent, Module module, File root) {
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root);
        Disposable attachment = Disposer.newDisposable(parent, "zul library " + root.getName());
        PsiTestUtil.addLibrary(attachment, module, "zul-" + root.getName(), root.getParent(), root.getName());
        return attachment;
    }

    /** Writes a real {@code jarFileName} of {@code versionUid}, without a manifest, into a new directory. */
    static File zulJar(String jarFileName, String versionUid) throws IOException {
        File jarFile = new File(FileUtil.createTempDirectory("zul-jar", null, true), jarFileName);
        try (JarOutputStream jar = new JarOutputStream(new FileOutputStream(jarFile))) {
            jar.putNextEntry(new JarEntry(ZUL_VERSION_CLASS));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry(LANG_DEFINITION));
            jar.write(langDefinition(versionUid).getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(jarFile);
        return jarFile;
    }

    /**
     * Declares {@code jarFile} as a module library, whether or not it exists, like a Maven
     * dependency whose jar may not be downloaded yet, until {@code parent} is disposed.
     */
    static void declareJar(Disposable parent, Module module, File jarFile) {
        String libraryName = "declared " + jarFile.getName();
        ModuleRootModificationUtil.addModuleLibrary(module, libraryName,
                List.of(VfsUtil.getUrlForLibraryRoot(jarFile)), List.of());
        Disposer.register(parent, () -> ModuleRootModificationUtil.updateModel(module, model -> {
            for (OrderEntry entry : model.getOrderEntries()) {
                if (entry instanceof LibraryOrderEntry library && libraryName.equals(library.getLibraryName())) {
                    model.removeOrderEntry(entry);
                }
            }
        }));
    }

    /** A path where no jar exists, named {@code jarFileName}. */
    static File missingJar(String jarFileName) throws IOException {
        return new File(FileUtil.createTempDirectory("zul-missing", null, true), jarFileName);
    }

    private static String langDefinition(String versionUid) {
        return "<language>\n  <version>\n    <version-class>org.zkoss.zul.Version</version-class>\n"
                + "    <version-uid>" + versionUid + "</version-uid>\n  </version>\n</language>\n";
    }
}
