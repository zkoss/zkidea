package org.zkoss.zkidea.dom;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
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
 * Tells whether a module uses ZK 11 or later by the version of its {@code zul} jar: the major
 * version in {@code <version-uid>} of the jar's {@code metainfo/zk/lang.xml} is 11 or more. This
 * counts every 11.x build, FL builds without the utility-class manifest included. The jar is found
 * by {@code org/zkoss/zul/Version.class}, since other ZK jars such as {@code zhtml} ship their own
 * {@code lang.xml}. A missing jar, file or version, or one that cannot be read, is not ZK 11.
 *
 * <p>Walks library roots only, no index, so it also works in dumb mode. The result is cached per
 * module until the project's roots or that {@code lang.xml} change. A jar that is declared but not
 * on disk yet does not count.
 */
public final class ZkVersionDetector {

	private static final Logger LOG = Logger.getInstance(ZkVersionDetector.class);

	public static final String UTILITY_CLASS_MANIFEST_PATH = "web/zul/css/utility-classes.json";

	private static final String ZUL_VERSION_CLASS_PATH = "org/zkoss/zul/Version.class";
	private static final String LANG_DEFINITION_PATH = "metainfo/zk/lang.xml";
	private static final Pattern VERSION_UID_MAJOR = Pattern.compile("<version-uid>\\s*(\\d{1,9})");
	private static final int ZK11_MAJOR_VERSION = 11;

	private static final Key<CachedValue<VirtualFile>> MANIFEST_CACHE_KEY =
			Key.create("zkidea.utilityClassManifest");
	private static final Key<CachedValue<VirtualFile>> ZUL_VERSION_CLASS_CACHE_KEY =
			Key.create("zkidea.zulVersionClass");
	private static final Key<CachedValue<Boolean>> ZK11_CACHE_KEY = Key.create("zkidea.isZk11");

	private ZkVersionDetector() {
	}

	/** The module's utility-class manifest; only ZK jars from 11.0.0-Beta have one. */
	@NotNull
	public static Optional<VirtualFile> findUtilityClassManifest(@NotNull Module module) {
		return Optional.ofNullable(
				ZkLibraryFileLocator.find(module, UTILITY_CLASS_MANIFEST_PATH, MANIFEST_CACHE_KEY));
	}

	public static boolean isZk11(@NotNull Module module) {
		CachedValuesManager cachedValues = CachedValuesManager.getManager(module.getProject());
		return cachedValues.getCachedValue(module, ZK11_CACHE_KEY, () -> detectZk11(module), false);
	}

	/** Whether the element's module uses ZK 11+; {@code false} when it belongs to no module. */
	public static boolean isZk11(@Nullable PsiElement element) {
		Module module = element == null ? null : ModuleUtilCore.findModuleForPsiElement(element);
		return module != null && isZk11(module);
	}

	@NotNull
	private static CachedValueProvider.Result<Boolean> detectZk11(@NotNull Module module) {
		ProjectRootManager rootManager = ProjectRootManager.getInstance(module.getProject());
		VirtualFile langDefinition = findZulLangDefinition(module, rootManager);
		if (langDefinition == null) {
			return CachedValueProvider.Result.create(false, rootManager);
		}
		return CachedValueProvider.Result.create(declaresZk11OrLater(langDefinition), rootManager,
				langDefinition);
	}

	@Nullable
	private static VirtualFile findZulLangDefinition(@NotNull Module module,
			@NotNull ProjectRootManager rootManager) {
		VirtualFile versionClass = ZkLibraryFileLocator.find(module, ZUL_VERSION_CLASS_PATH,
				ZUL_VERSION_CLASS_CACHE_KEY);
		if (versionClass == null) {
			return null;
		}
		// The library root, not the file system root: a zul library can also be a directory.
		VirtualFile zulRoot = rootManager.getFileIndex().getClassRootForFile(versionClass);
		return zulRoot == null ? null : zulRoot.findFileByRelativePath(LANG_DEFINITION_PATH);
	}

	/** Whether {@code <version-uid>} starts with 11 or more, as {@code 11.0.0.FL.20260812} does. */
	private static boolean declaresZk11OrLater(@NotNull VirtualFile langDefinition) {
		String text;
		try {
			text = VfsUtilCore.loadText(langDefinition);
		} catch (IOException e) {
			LOG.warn("Cannot read the ZK version from " + langDefinition.getPath(), e);
			return false;
		}
		Matcher matcher = VERSION_UID_MAJOR.matcher(text);
		return matcher.find() && Integer.parseInt(matcher.group(1)) >= ZK11_MAJOR_VERSION;
	}
}
