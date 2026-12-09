package org.zkoss.zkidea.dom;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.xml.XmlFile;
import com.intellij.xml.XmlSchemaProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.dom.ZkDomElementDescriptorHolder.FileKind;
import org.zkoss.zkidea.lang.ZkConfigSchemaProvider;
import org.zkoss.zkidea.lang.ZulSchemaProvider;

import java.util.Map;

/**
 * Resolves the ZUL and {@code zk.xml} namespaces to the schema of the module's ZK jar, falling
 * back like {@link ZkDomElementDescriptorHolder} (issue #96).
 *
 * <p>{@link ZkDomElementDescriptorProvider} answers every tag the jar's schema knows, but the
 * platform resolves these namespaces on its own too: for a declared {@code xmlns}, and for a tag
 * the jar's schema does not know (e.g. {@code <codeeditor>} on ZK 10), which reaches the namespace
 * through the schema's {@code xs:any}. That is why the namespaces are not registered as standard
 * resources: a registered location is used before any schema provider is asked.
 */
public class ZkLibrarySchemaProvider extends XmlSchemaProvider implements DumbAware {

	private static final Map<String, FileKind> KIND_BY_NAMESPACE = Map.of(
			ZulSchemaProvider.ZUL_SCHEMA_URL, FileKind.ZUL_FILE,
			ZkConfigSchemaProvider.ZK_CONFIG_SCHEMA_URL, FileKind.ZK_CONFIG_FILE);

	// Any XML file may declare these namespaces, e.g. a zk.xml under another name.
	@Override
	public boolean isAvailable(@NotNull XmlFile file) {
		return true;
	}

	@Override
	@Nullable
	public XmlFile getSchema(@NotNull String url, @Nullable Module module, @NotNull PsiFile baseFile) {
		FileKind kind = KIND_BY_NAMESPACE.get(url);
		if (kind == null) {
			return null;
		}
		Project project = baseFile.getProject();
		VirtualFile schema = ZkDomElementDescriptorHolder.getInstance(project).findSchemaFile(module, kind);
		PsiFile schemaFile = schema == null ? null : PsiManager.getInstance(project).findFile(schema);
		return schemaFile instanceof XmlFile ? (XmlFile) schemaFile : null;
	}
}
