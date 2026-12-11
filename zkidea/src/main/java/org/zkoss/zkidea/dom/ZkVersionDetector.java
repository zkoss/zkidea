package org.zkoss.zkidea.dom;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells the ZK version of a module by its {@code zul} jar: the {@code <version-uid>} of the jar's
 * {@code metainfo/zk/lang.xml}, read as a {@link ZkVersion}. The module uses ZK 11 or later when its
 * major version is 11 or more, which counts every 11.x build, FL builds without the utility-class
 * manifest included. The jar is found by {@code org/zkoss/zul/Version.class}, since other ZK jars
 * such as {@code zhtml} ship their own {@code lang.xml}. A missing jar, file or version, or one that
 * cannot be read, has no version and is not ZK 11.
 *
 * <p>Walks library roots only, no index, so it also works in dumb mode. The result is cached per
 * module until the project's roots or that {@code lang.xml} change. A jar that is declared but not
 * on disk yet does not count.
 *
 * <p>Call under a read action.
 */
public final class ZkVersionDetector {

	private static final Logger LOG = Logger.getInstance(ZkVersionDetector.class);

	public static final String UTILITY_CLASS_MANIFEST_PATH = "web/zul/css/utility-classes.json";

	private static final String ZUL_VERSION_CLASS_PATH = "org/zkoss/zul/Version.class";
	private static final String LANG_DEFINITION_PATH = "metainfo/zk/lang.xml";
	private static final Pattern VERSION_UID = Pattern.compile("<version-uid>([^<]*)");
	private static final int ZK11_MAJOR_VERSION = 11;

	private static final Key<CachedValue<Optional<ZkVersion>>> VERSION_CACHE_KEY = Key.create("zkidea.zkVersion");

	private ZkVersionDetector() {
	}

	/**
	 * The module's utility-class manifest, from the first library root that has one in classpath
	 * order; only ZK jars from 11.0.0-Beta have one.
	 */
	@NotNull
	public static Optional<VirtualFile> findUtilityClassManifest(@NotNull Module module) {
		return Optional.ofNullable(
				ZkLibraryFileLocator.find(module, UTILITY_CLASS_MANIFEST_PATH));
	}

	/** The version of the module's {@code zul} jar; empty when there is none or it says no version. */
	@NotNull
	public static Optional<ZkVersion> zkVersion(@NotNull Module module) {
		CachedValuesManager cachedValues = CachedValuesManager.getManager(module.getProject());
		return cachedValues.getCachedValue(module, VERSION_CACHE_KEY, () -> detectVersion(module), false);
	}

	public static boolean isZk11(@NotNull Module module) {
		return zkVersion(module).map(version -> version.major() >= ZK11_MAJOR_VERSION).orElse(false);
	}

	/** Whether the element's module uses ZK 11+; {@code false} when it belongs to no module. */
	public static boolean isZk11(@Nullable PsiElement element) {
		Module module = element == null ? null : ModuleUtilCore.findModuleForPsiElement(element);
		return module != null && isZk11(module);
	}

	@NotNull
	private static CachedValueProvider.Result<Optional<ZkVersion>> detectVersion(@NotNull Module module) {
		ProjectRootManager rootManager = ProjectRootManager.getInstance(module.getProject());
		VirtualFile langDefinition = findZulLangDefinition(module, rootManager);
		if (langDefinition == null) {
			return CachedValueProvider.Result.create(Optional.empty(), rootManager);
		}
		String text;
		try {
			text = VfsUtilCore.loadText(langDefinition);
		} catch (IOException e) {
			LOG.warn("Cannot read the ZK version from " + langDefinition.getPath(), e);
			// Not cached: the jar may still be downloading.
			return CachedValueProvider.Result.create(Optional.empty(), ModificationTracker.EVER_CHANGED);
		}
		return CachedValueProvider.Result.create(declaredVersion(text), rootManager, langDefinition);
	}

	@Nullable
	private static VirtualFile findZulLangDefinition(@NotNull Module module,
			@NotNull ProjectRootManager rootManager) {
		VirtualFile versionClass = ZkLibraryFileLocator.find(module, ZUL_VERSION_CLASS_PATH);
		if (versionClass == null) {
			return null;
		}
		// The library root, not the file system root: a zul library can also be a directory.
		VirtualFile zulRoot = rootManager.getFileIndex().getClassRootForFile(versionClass);
		return zulRoot == null ? null : zulRoot.findFileByRelativePath(LANG_DEFINITION_PATH);
	}

	@NotNull
	private static Optional<ZkVersion> declaredVersion(@NotNull String langDefinition) {
		Matcher matcher = VERSION_UID.matcher(langDefinition);
		return matcher.find() ? ZkVersion.parse(matcher.group(1)) : Optional.empty();
	}
}
