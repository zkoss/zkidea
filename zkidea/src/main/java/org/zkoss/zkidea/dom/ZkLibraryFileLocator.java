package org.zkoss.zkidea.dom;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.dom.ZkDomElementDescriptorHolder.FileKind;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds a file that a ZK jar on a module's classpath ships: the schema ({@code metainfo/xml/zul.xsd},
 * {@code metainfo/xml/zk.xsd}), so a file is checked against the ZK version its module uses
 * (issue #96), or the files {@link ZkVersionDetector} reads. Every library root
 * counts, in classpath order, as ZK itself would load it.
 *
 * <p>Walks library roots only, no index, so it also works in dumb mode. The result is cached per
 * module and path until the project's roots change (re-import, dependency change, jar download).
 */
final class ZkLibraryFileLocator {

	private static final Map<String, Key<CachedValue<VirtualFile>>> CACHE_KEYS = new ConcurrentHashMap<>();

	private ZkLibraryFileLocator() {
	}

	@Nullable
	static VirtualFile find(@NotNull Module module, @NotNull FileKind kind) {
		String schemaPath = kind.getLibrarySchemaPath();
		if (schemaPath == null) {
			return null;
		}
		return find(module, schemaPath);
	}

	@Nullable
	static VirtualFile find(@NotNull Module module, @NotNull String relativePath) {
		Key<CachedValue<VirtualFile>> cacheKey =
				CACHE_KEYS.computeIfAbsent(relativePath, path -> Key.create("zkidea.libraryFile." + path));
		Project project = module.getProject();
		return CachedValuesManager.getManager(project).getCachedValue(module, cacheKey,
				() -> CachedValueProvider.Result.create(findInLibraries(module, relativePath),
						ProjectRootManager.getInstance(project)),
				false);
	}

	@Nullable
	private static VirtualFile findInLibraries(@NotNull Module module, @NotNull String relativePath) {
		OrderEnumerator libraries = OrderEnumerator.orderEntries(module).recursively().librariesOnly();
		for (VirtualFile root : libraries.classes().getRoots()) {
			VirtualFile file = root.findFileByRelativePath(relativePath);
			if (file != null) {
				return file;
			}
		}
		return null;
	}
}
