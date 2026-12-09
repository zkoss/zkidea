package org.zkoss.zkidea.marble;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.ZkVersionDetector;

import java.util.Optional;

/**
 * The one place that decides whether a {@code .zul} file gets Marble utility classes (issue #89),
 * and from which list. Completion, Quick Documentation and the misspelling inspection all ask here.
 *
 * <ul>
 *   <li>Not a {@code .zul} file, no module, or a theme other than Marble: none.</li>
 *   <li>ZK 11+ (by the {@code zul} jar's version): the manifest in that jar. None when the jar has
 *       no manifest (FL builds before 2026-10-28) or the manifest cannot be read.</li>
 *   <li>No {@code zul} jar on disk, but a ZK 11+ one is declared: the bundled list, completion only.</li>
 *   <li>Otherwise (ZK 10 or older, no ZK): none.</li>
 * </ul>
 *
 * <p>Uses no index, so it also works in dumb mode. Call under a read action.
 */
final class UtilityClassCatalogs {

    private static final String ZUL_EXTENSION = "zul";

    private UtilityClassCatalogs() {
    }

    /** The catalog for the file holding {@code element}, which may be in a completion copy. */
    @NotNull
    static Optional<UtilityClassCatalog> forElement(@NotNull PsiElement element) {
        PsiFile containingFile = element.getContainingFile();
        if (containingFile == null) {
            return Optional.empty();
        }
        PsiFile file = containingFile.getOriginalFile();
        if (!FileUtilRt.extensionEquals(file.getName(), ZUL_EXTENSION)) {
            return Optional.empty();
        }
        Module module = ModuleUtilCore.findModuleForFile(file);
        if (module == null || !MarbleTheme.isMarble(file)) {
            return Optional.empty();
        }
        return forModule(module);
    }

    @NotNull
    private static Optional<UtilityClassCatalog> forModule(@NotNull Module module) {
        if (ZkVersionDetector.isZk11(module)) {
            return ZkVersionDetector.findUtilityClassManifest(module)
                    .filter(VirtualFile::isValid)
                    .flatMap(UtilityClassManifests::load);
        }
        if (DeclaredZulJars.awaitsZk11Download(module)) {
            return Optional.of(UtilityClassManifests.bundled());
        }
        return Optional.empty();
    }
}
