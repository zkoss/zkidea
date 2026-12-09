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

import java.util.EnumMap;
import java.util.Map;

/**
 * Finds the schema that a ZK jar on a module's classpath ships ({@code metainfo/xml/zul.xsd},
 * {@code metainfo/xml/zk.xsd}), so a file is checked against the ZK version its module uses
 * (issue #96). Every library root counts, in classpath order, as ZK itself would load it.
 *
 * <p>Walks library roots only, no index, so it also works in dumb mode. The result is cached per
 * module and kind until the project's roots change (re-import, dependency change, jar download).
 */
final class ZkLibrarySchemaLocator {

	private static final Map<FileKind, Key<CachedValue<VirtualFile>>> CACHE_KEYS =
			new EnumMap<>(FileKind.class);

	static {
		for (FileKind kind : FileKind.values()) {
			CACHE_KEYS.put(kind, Key.create("zkidea.librarySchema." + kind));
		}
	}

	private ZkLibrarySchemaLocator() {
	}

	@Nullable
	static VirtualFile find(@NotNull Module module, @NotNull FileKind kind) {
		String schemaPath = kind.getLibrarySchemaPath();
		if (schemaPath == null) {
			return null;
		}
		Project project = module.getProject();
		return CachedValuesManager.getManager(project).getCachedValue(module, CACHE_KEYS.get(kind),
				() -> CachedValueProvider.Result.create(findInLibraries(module, schemaPath),
						ProjectRootManager.getInstance(project)),
				false);
	}

	@Nullable
	private static VirtualFile findInLibraries(@NotNull Module module, @NotNull String schemaPath) {
		OrderEnumerator libraries = OrderEnumerator.orderEntries(module).recursively().librariesOnly();
		for (VirtualFile root : libraries.classes().getRoots()) {
			VirtualFile schema = root.findFileByRelativePath(schemaPath);
			if (schema != null) {
				return schema;
			}
		}
		return null;
	}
}
