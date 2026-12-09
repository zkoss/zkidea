package org.zkoss.zkidea.dom;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.LibraryOrderEntry;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.roots.OrderEntry;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.testFramework.PsiTestUtil;

import java.io.File;
import java.util.List;

/**
 * Library roots that stand in for {@code zul} jars of two ZK versions (issue #96). Each is a
 * directory holding {@code metainfo/xml/zul.xsd} and {@code metainfo/xml/zk.xsd}, laid out like
 * the jar: {@link #OLD} has neither {@code codeeditor} nor {@code csp-enabled}, {@link #NEW} has
 * both, and neither has {@code listbox}, which the bundled schema does.
 */
final class ZkSchemaLibraries {

    static final String OLD = "v-old";
    static final String NEW = "v-new";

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
