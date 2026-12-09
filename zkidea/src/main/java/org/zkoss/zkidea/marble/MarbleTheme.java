package org.zkoss.zkidea.marble;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ContentEntry;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.roots.SourceFolder;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * Whether a {@code .zul} page uses the Marble theme, by {@code org.zkoss.theme.preferred} in its
 * module's {@code zk.xml}: unset or {@code marble} is Marble, ZK 11's default. A theme chosen at
 * run time by cookie or theme-jar priority cannot be seen and counts as Marble.
 *
 * <p>{@code zk.xml} is the first {@code WEB-INF/zk.xml} in the page's directory or above it within
 * the project content, else {@code metainfo/zk/zk.xml} in a source or resource root of the module
 * (a Spring Boot layout). No index is used, so it also works in dumb mode. It is read through PSI,
 * so an unsaved edit counts.
 */
final class MarbleTheme {

    private static final String THEME_PROPERTY = "org.zkoss.theme.preferred";
    private static final String MARBLE = "marble";
    private static final String WEB_INF_ZK_XML = "WEB-INF/zk.xml";
    private static final String CLASSPATH_ZK_XML = "metainfo/zk/zk.xml";
    private static final String LIBRARY_PROPERTY = "library-property";

    private MarbleTheme() {
    }

    /** Call with the original file, not a completion copy: a copy has no directory to search from. */
    static boolean isMarble(@NotNull PsiFile zulFile) {
        Project project = zulFile.getProject();
        return CachedValuesManager.getCachedValue(zulFile, () -> CachedValueProvider.Result.create(
                findPreferredTheme(zulFile).map(MARBLE::equals).orElse(true),
                PsiModificationTracker.getInstance(project),
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                ProjectRootManager.getInstance(project)));
    }

    @NotNull
    private static Optional<String> findPreferredTheme(@NotNull PsiFile zulFile) {
        return findZkXml(zulFile)
                .map(zkXml -> PsiManager.getInstance(zulFile.getProject()).findFile(zkXml))
                .flatMap(MarbleTheme::readPreferredTheme);
    }

    @NotNull
    private static Optional<VirtualFile> findZkXml(@NotNull PsiFile zulFile) {
        VirtualFile page = zulFile.getVirtualFile();
        Module module = ModuleUtilCore.findModuleForFile(zulFile);
        if (page == null || module == null) {
            return Optional.empty();
        }
        return findInWebInfAbove(page, ProjectFileIndex.getInstance(zulFile.getProject()))
                .or(() -> findInSourceRoots(module));
    }

    @NotNull
    private static Optional<VirtualFile> findInWebInfAbove(@NotNull VirtualFile page,
                                                           @NotNull ProjectFileIndex fileIndex) {
        for (VirtualFile dir = page.getParent(); dir != null && fileIndex.isInContent(dir); dir = dir.getParent()) {
            VirtualFile zkXml = dir.findFileByRelativePath(WEB_INF_ZK_XML);
            if (zkXml != null) {
                return Optional.of(zkXml);
            }
        }
        return Optional.empty();
    }

    @NotNull
    private static Optional<VirtualFile> findInSourceRoots(@NotNull Module module) {
        for (ContentEntry contentEntry : ModuleRootManager.getInstance(module).getContentEntries()) {
            for (SourceFolder sourceFolder : contentEntry.getSourceFolders()) {
                VirtualFile root = sourceFolder.getFile();
                VirtualFile zkXml = root == null ? null : root.findFileByRelativePath(CLASSPATH_ZK_XML);
                if (zkXml != null) {
                    return Optional.of(zkXml);
                }
            }
        }
        return Optional.empty();
    }

    /** The non-blank value of the theme property, when {@code zk.xml} sets one. */
    @NotNull
    private static Optional<String> readPreferredTheme(@NotNull PsiFile zkXml) {
        XmlTag root = zkXml instanceof XmlFile xmlFile ? xmlFile.getRootTag() : null;
        if (root == null) {
            return Optional.empty();
        }
        for (XmlTag property : root.findSubTags(LIBRARY_PROPERTY)) {
            if (THEME_PROPERTY.equals(StringUtil.trim(property.getSubTagText("name")))) {
                return Optional.ofNullable(StringUtil.nullize(property.getSubTagText("value"), true))
                        .map(String::trim);
            }
        }
        return Optional.empty();
    }
}
