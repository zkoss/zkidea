package org.zkoss.zkidea.dom;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.LibraryOrderEntry;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.roots.OrderEntry;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.testFramework.PsiTestUtil;

import java.io.File;
import java.util.List;

/**
 * Library roots that stand in for {@code zul} jars of two ZK versions (issue #96). Each is a
 * directory holding {@code metainfo/xml/zul.xsd} and {@code metainfo/xml/zk.xsd}, laid out like
 * the jar: {@link #OLD} has neither {@code codeeditor} nor {@code csp-enabled}, {@link #NEW} has
 * both, and neither has {@code listbox}, which the bundled schema does.
 *
 * <p>For the ZK version (issue #89-A) each also holds {@code org/zkoss/zul/Version.class} and
 * {@code metainfo/zk/lang.xml}: {@link #OLD} is 10.3.1 and {@link #NEW} is 11.0.0 with the
 * utility-class manifest. {@link #EARLY_FL} is an 11.0 FL build without the manifest, and
 * {@link #ZHTML} stands for the {@code zhtml} jar, whose own {@code lang.xml} says 11.0.0.
 */
final class ZkSchemaLibraries {

    static final String OLD = "v-old";
    static final String NEW = "v-new";
    static final String EARLY_FL = "v-fl-early";
    static final String ZHTML = "zhtml-11";

    private ZkSchemaLibraries() {
    }

    static String dir() {
        String repoRoot = System.getProperty("zkidea.repoRoot");
        File base = repoRoot != null ? new File(repoRoot, "zkidea") : new File("").getAbsoluteFile();
        return new File(base, "src/test/testData/schema").getAbsolutePath();
    }

    static String schemaPath(String version, String fileName) {
        return dir() + "/" + version + "/metainfo/xml/" + fileName;
    }

    static void allowAccess(Disposable parent) {
        VfsRootAccess.allowRootAccess(parent, dir());
        refreshFixtures();
    }

    /**
     * The test sandbox keeps its VFS between runs, which would hide fixture files added since. A
     * recursive refresh only visits directories already loaded in this run, so load them all first.
     */
    private static void refreshFixtures() {
        VirtualFile fixtures = LocalFileSystem.getInstance().refreshAndFindFileByPath(dir());
        VfsUtilCore.iterateChildrenRecursively(fixtures, null, file -> true);
        VfsUtil.markDirtyAndRefresh(false, true, true, fixtures);
    }

    /**
     * Declares a library whose root does not exist yet, like a Maven dependency whose jar is not
     * downloaded, until {@code parent} is disposed.
     */
    static void declareMissing(Disposable parent, Module module, File root) {
        String libraryName = "zul-not-downloaded";
        ModuleRootModificationUtil.addModuleLibrary(module, libraryName,
                List.of(VfsUtilCore.pathToUrl(root.getPath())), List.of());
        Disposer.register(parent, () -> ModuleRootModificationUtil.updateModel(module, model -> {
            for (OrderEntry entry : model.getOrderEntries()) {
                if (entry instanceof LibraryOrderEntry && libraryName.equals(((LibraryOrderEntry) entry).getLibraryName())) {
                    model.removeOrderEntry(entry);
                }
            }
        }));
    }

    /** Attaches the library to the module until the returned handle is disposed. */
    static Disposable attach(Disposable parent, Module module, String version) {
        Disposable attachment = Disposer.newDisposable(parent, "zul library " + version);
        PsiTestUtil.addLibrary(attachment, module, "zul-" + version, dir(), version);
        return attachment;
    }
}
