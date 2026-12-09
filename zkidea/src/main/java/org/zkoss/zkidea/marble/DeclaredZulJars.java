package org.zkoss.zkidea.marble;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.JarFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells when a module's ZK 11 {@code zul} jar is declared but not downloaded yet (e.g. Maven is
 * still resolving), the one case the bundled utility-class list stands in for. The version comes
 * from the declared file name, since there is no jar to read it from.
 */
final class DeclaredZulJars {

    /** {@code zul-11.0.0.jar}, {@code zul-11.0.0-Beta.jar}, {@code zul-11.0.0.FL.20261028-Eval.jar}. */
    private static final Pattern ZUL_JAR_NAME = Pattern.compile("zul-(\\d{1,9})\\.[^/]*\\.jar");
    private static final String ZUL_VERSION_CLASS = "org/zkoss/zul/Version.class";
    private static final int ZK11_MAJOR_VERSION = 11;

    private static final Key<CachedValue<Boolean>> AWAITS_ZK11_KEY = Key.create("zkidea.awaitsZk11ZulJar");

    private DeclaredZulJars() {
    }

    /**
     * Whether no {@code zul} library of the module is on disk, while one of the declared
     * {@code zul} jars is named as version 11 or later. Cached until the project roots change,
     * which includes a declared jar appearing on disk.
     */
    static boolean awaitsZk11Download(@NotNull Module module) {
        ProjectRootManager rootManager = ProjectRootManager.getInstance(module.getProject());
        return CachedValuesManager.getManager(module.getProject()).getCachedValue(module, AWAITS_ZK11_KEY,
                () -> CachedValueProvider.Result.create(computeAwaitsZk11Download(module), rootManager), false);
    }

    private static boolean computeAwaitsZk11Download(@NotNull Module module) {
        OrderEnumerator libraries = OrderEnumerator.orderEntries(module).recursively().librariesOnly();
        if (hasZulRootOnDisk(libraries)) {
            return false;
        }
        return Arrays.stream(libraries.classes().getUrls())
                .map(DeclaredZulJars::zulMajorVersion)
                .flatMap(Optional::stream)
                .anyMatch(major -> major >= ZK11_MAJOR_VERSION);
    }

    private static boolean hasZulRootOnDisk(@NotNull OrderEnumerator libraries) {
        for (VirtualFile root : libraries.classes().getRoots()) {
            if (root.findFileByRelativePath(ZUL_VERSION_CLASS) != null) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    private static Optional<Integer> zulMajorVersion(@NotNull String libraryRootUrl) {
        String path = StringUtil.trimEnd(VfsUtilCore.urlToPath(libraryRootUrl), JarFileSystem.JAR_SEPARATOR);
        Matcher matcher = ZUL_JAR_NAME.matcher(PathUtil.getFileName(path));
        return matcher.matches() ? Optional.of(Integer.parseInt(matcher.group(1))) : Optional.empty();
    }
}
