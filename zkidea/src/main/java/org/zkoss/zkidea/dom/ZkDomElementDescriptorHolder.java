/* ZulDomElementDescriptorHolder.java

	Purpose:
		
	Description:
		
	History:
		Jul 10 5:46 PM 2015, Created by jumperchen

Copyright (C) 2015 Potix Corporation. All Rights Reserved.

*/
package org.zkoss.zkidea.dom;

import com.intellij.javaee.ExternalResourceManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlElementDescriptor;
import com.intellij.xml.impl.schema.XmlNSDescriptorImpl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.lang.*;
import org.zkoss.zkidea.lang.ZkConfigSchemaProvider;
import org.zkoss.zkidea.lang.LangAddonSchemaProvider;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Project-level service that supplies schema-based XML element descriptors for ZK files
 * ({@code .zul}, {@code zk.xml}, {@code lang-addon.xml}), so they get completion and validation
 * without an {@code xmlns} declaration.
 *
 * <h3>Which schema a file uses (issue #96)</h3>
 * <ol>
 *   <li>For a {@code .zul} file or {@code zk.xml}: the {@code metainfo/xml/zul.xsd} or
 *       {@code zk.xsd} of the first library on the file's module classpath that has one
 *       ({@link ZkLibraryFileLocator}), so the file follows the module's ZK version.</li>
 *   <li>Otherwise, and always for {@code lang-addon.xml}: {@link #findSchemaFile(FileKind)},
 *       which is the {@link ExternalResourceManager} location, then the copy bundled in the
 *       plugin.</li>
 * </ol>
 * {@link ZkLibrarySchemaProvider} applies the same rule wherever the platform resolves the ZUL or
 * {@code zk.xml} namespace itself.
 *
 * <h3>Caching</h3>
 * The library lookup is cached per module until the project roots change. The parsed schema is
 * cached on the schema file itself, so editing a ZK file does not parse it again and modules that
 * share a jar share one descriptor. The fallback lookup is not cached, so a schema that is not
 * reachable yet (cold start) is retried on the next call.
 *
 * @see ZkDomElementDescriptorProvider
 * @author jumperchen
 */
public class ZkDomElementDescriptorHolder {
	private static final Logger LOG = Logger.getInstance(ZkDomElementDescriptorHolder.class);
	private static final Key<CachedValue<XmlNSDescriptorImpl>> SCHEMA_DESCRIPTOR_KEY =
			Key.create("zkidea.schemaDescriptor");
	private final Project myProject;

	public ZkDomElementDescriptorHolder(Project project) {
		this.myProject = project;
	}

	public static ZkDomElementDescriptorHolder getInstance(@NotNull Project project) {
		return project.getService(ZkDomElementDescriptorHolder.class);
	}

	@Nullable
	public XmlElementDescriptor getDescriptor(@NotNull XmlTag tag) {
		PsiFile file = tag.getContainingFile();
		FileKind kind = getFileKind(file);
		if (kind == null) {
			return null;
		}
		XmlNSDescriptorImpl desc = getSchemaDescriptor(file, kind);
		if (desc == null) {
			return null;
		}

		LOG.assertTrue(tag.isValid());
		LOG.assertTrue(desc.isValid());
		XmlElementDescriptor descriptor = desc.getElementDescriptor(tag.getName(), desc.getDefaultNamespace());
		if (kind == FileKind.ZUL_FILE && descriptor != null) {
			return new ZulChildCompletionDescriptor(descriptor);
		}
		return descriptor;
	}

	/**
	 * The bare names of the elements in the ZUL schema {@code file} uses, the same source as tag
	 * completion (issue #94); empty when there is no schema.
	 */
	@NotNull
	public Set<String> getZulElementNames(@NotNull PsiFile file) {
		XmlNSDescriptorImpl schema = getSchemaDescriptor(file, FileKind.ZUL_FILE);
		if (schema == null) {
			return Set.of();
		}
		return Arrays.stream(schema.getRootElementsDescriptors(null))
				.map(XmlElementDescriptor::getName)
				.collect(Collectors.toUnmodifiableSet());
	}

	/** The parsed schema {@code file} is checked against. Package-private for tests. */
	@Nullable
	XmlNSDescriptorImpl getSchemaDescriptor(@NotNull PsiFile file, @NotNull FileKind kind) {
		VirtualFile schema = findSchemaFile(ModuleUtilCore.findModuleForPsiElement(file), kind);
		PsiFile schemaFile = schema == null ? null : PsiManager.getInstance(myProject).findFile(schema);
		if (!(schemaFile instanceof XmlFile)) {
			return null;
		}
		return CachedValuesManager.getCachedValue(schemaFile, SCHEMA_DESCRIPTOR_KEY,
				() -> CachedValueProvider.Result.create(parseSchema((XmlFile) schemaFile), schemaFile));
	}

	/** The schema for {@code kind} in {@code module}: its ZK jar's copy, else the fallback. */
	@Nullable
	VirtualFile findSchemaFile(@Nullable Module module, @NotNull FileKind kind) {
		VirtualFile librarySchema = module == null ? null : ZkLibraryFileLocator.find(module, kind);
		return librarySchema != null ? librarySchema : findSchemaFile(kind);
	}

	@NotNull
	private static XmlNSDescriptorImpl parseSchema(@NotNull XmlFile schemaFile) {
		XmlNSDescriptorImpl descriptor = new XmlNSDescriptorImpl();
		descriptor.init(schemaFile);
		return descriptor;
	}

	/**
	 * Locates the XSD schema {@link VirtualFile} for the given file kind.
	 *
	 * <p>Resolution order:
	 * <ol>
	 *   <li>Ask {@link ExternalResourceManager} for a registered location (may point to an
	 *       on-disk copy maintained by {@code ZKProjectsManager}).</li>
	 *   <li>Classpath fallback — the XSD is always bundled inside the plugin JAR. This covers
	 *       cold-start scenarios where the sandbox config persists a <em>stale path from a
	 *       previous session</em> (e.g., {@code /workspace/SUPPORT/plugin-test} instead of the
	 *       actual XSD, because {@code clean} only wipes {@code build/}, not {@code .sandbox/}),
	 *       as well as cases where the schema file was not yet created or VFS has not yet indexed
	 *       the plugin JAR.</li>
	 * </ol>
	 *
	 * Package-private for unit testing.
	 */
	@Nullable
	VirtualFile findSchemaFile(ZkDomElementDescriptorHolder.FileKind kind) {
		String schemaUrl = kind.getSchemaUrl();
		String location = ExternalResourceManager.getInstance().getResourceLocation(schemaUrl, "");

		VirtualFile schema = null;
		if (!schemaUrl.equals(location)) {
			// ExternalResourceManager has a registered location; try to resolve it.
			try {
				// ZKProjectsManager builds the location as "file:" + raw filesystem path.
				// On macOS the path contains "Application Support" (a space), making it an
				// invalid URI for URI.create(). Path.of(rawPath).toUri() uses the OS path
				// abstraction to encode ALL special characters (spaces, #, etc.) correctly.
				// For other schemes (jar:, https:) the URL is pre-encoded by the class loader.
				URL url = location.startsWith("file:")
						? Path.of(location.substring("file:".length())).toUri().toURL()
						: URI.create(location).toURL();
				schema = VfsUtil.findFileByURL(url);
			} catch (MalformedURLException | IllegalArgumentException e) {
				LOG.warn("Failed to resolve schema URL for location: " + location
						+ ", falling back to classpath", e);
			}
		}

		if (schema == null) {
			URL classpathUrl = ZkDomElementDescriptorHolder.class.getClassLoader()
					.getResource(kind.getSchemaClassPath());
			if (classpathUrl != null) {
				schema = VfsUtil.findFileByURL(classpathUrl);
			}
		}

		return schema;
	}

	@Nullable
	private static ZkDomElementDescriptorHolder.FileKind getFileKind(PsiFile file) {
		if (ZulDomUtil.isLangAddonFile(file)) {
			return FileKind.LANG_ADDON_FILE;
		} else if (ZulDomUtil.isZkConfigFile(file)) {
			return FileKind.ZK_CONFIG_FILE;
		} else if (ZulDomUtil.isZKFile(file)) {
			return FileKind.ZUL_FILE;
		} else {
			return null;
		}
	}

	enum FileKind {
		ZUL_FILE {
			public String getSchemaUrl() {
				return ZulSchemaProvider.ZUL_PROJECT_SCHEMA_URL;
			}
			public String getSchemaClassPath() {
				return ZulSchemaProvider.ZUL_PROJECT_SCHEMA_PATH;
			}
			public String getLibrarySchemaPath() {
				return "metainfo/xml/zul.xsd";
			}
		},
		ZK_CONFIG_FILE {
			public String getSchemaUrl() {
				return ZkConfigSchemaProvider.ZK_CONFIG_PROJECT_SCHEMA_URL;
			}
			public String getSchemaClassPath() {
				return ZkConfigSchemaProvider.ZK_CONFIG_PROJECT_SCHEMA_PATH;
			}
			public String getLibrarySchemaPath() {
				return "metainfo/xml/zk.xsd";
			}
		},
		LANG_ADDON_FILE {
			public String getSchemaUrl() {
				return LangAddonSchemaProvider.LANG_ADDON_SCHEMA_URL;
			}
			public String getSchemaClassPath() {
				return LangAddonSchemaProvider.LANG_ADDON_PROJECT_SCHEMA_PATH;
			}
			public String getLibrarySchemaPath() {
				return null;
			}
		};

		FileKind() {
		}

		public abstract String getSchemaUrl();
		public abstract String getSchemaClassPath();
		/** Where a ZK jar keeps this kind's schema; {@code null} if only the bundled one applies. */
		@Nullable
		public abstract String getLibrarySchemaPath();
	}
}