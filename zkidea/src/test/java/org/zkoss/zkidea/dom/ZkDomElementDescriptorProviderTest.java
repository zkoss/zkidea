package org.zkoss.zkidea.dom;

import com.intellij.javaee.ExternalResourceManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlElementDescriptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.zkoss.zkidea.lang.ZulSchemaProvider;

import java.net.URL;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ZkDomElementDescriptorProvider} (delegation) and
 * {@link ZkDomElementDescriptorHolder} (file-kind guard and schema fallback).
 *
 * <p>Feature file: {@code zul-code-completion.feature} — scenarios
 * "ZkDomElementDescriptorProvider returns a non-null descriptor for a &lt;window&gt; tag"
 * and "ZkDomElementDescriptorProvider returns null for a tag in a plain XML file".
 *
 * <h3>Test split:</h3>
 * <ul>
 *   <li>{@code ZkDomElementDescriptorProvider} tests mock the holder entirely —
 *       they verify the delegation contract only.</li>
 *   <li>{@code ZkDomElementDescriptorHolder} tests use a real holder instance with
 *       mocked IntelliJ APIs where needed.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class ZkDomElementDescriptorProviderTest {

    private final ZkDomElementDescriptorProvider provider = new ZkDomElementDescriptorProvider();

    // ═══════════════════════════════════════════════════════════════════════════
    // ZkDomElementDescriptorProvider — delegation contract
    // The holder is mocked; only the provider's own code is exercised.
    // (No file-name stubs needed — the holder mock short-circuits the real lookup.)
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Feature: "ZkDomElementDescriptorProvider returns null for a tag in a plain XML file".
     * When the holder returns null (file not recognised as ZK), the provider propagates null.
     */
    @Test
    void getDescriptor_returnsNull_whenHolderReturnsNull() {
        Project project = mock(Project.class);
        XmlTag tag = mock(XmlTag.class);
        ZkDomElementDescriptorHolder holderMock = mock(ZkDomElementDescriptorHolder.class);

        when(tag.getProject()).thenReturn(project);
        when(holderMock.getDescriptor(tag)).thenReturn(null);

        try (MockedStatic<ZkDomElementDescriptorHolder> staticHolder =
                     mockStatic(ZkDomElementDescriptorHolder.class)) {
            staticHolder.when(() -> ZkDomElementDescriptorHolder.getInstance(project))
                    .thenReturn(holderMock);

            XmlElementDescriptor result = provider.getDescriptor(tag);

            assertNull(result, "Provider must propagate null from the holder");
        }
    }

    /**
     * Feature: "ZkDomElementDescriptorProvider returns a non-null descriptor for a &lt;window&gt; tag".
     * When the holder returns a descriptor, the provider must return exactly that descriptor.
     */
    @Test
    void getDescriptor_returnsDescriptor_whenHolderProvidesOne() {
        Project project = mock(Project.class);
        XmlTag windowTag = mock(XmlTag.class);
        XmlElementDescriptor expectedDescriptor = mock(XmlElementDescriptor.class);
        ZkDomElementDescriptorHolder holderMock = mock(ZkDomElementDescriptorHolder.class);

        when(windowTag.getProject()).thenReturn(project);
        when(holderMock.getDescriptor(windowTag)).thenReturn(expectedDescriptor);

        try (MockedStatic<ZkDomElementDescriptorHolder> staticHolder =
                     mockStatic(ZkDomElementDescriptorHolder.class)) {
            staticHolder.when(() -> ZkDomElementDescriptorHolder.getInstance(project))
                    .thenReturn(holderMock);

            XmlElementDescriptor result = provider.getDescriptor(windowTag);

            assertNotNull(result,
                    "Provider must return a non-null descriptor when the holder provides one");
            assertSame(expectedDescriptor, result,
                    "Provider must return the exact descriptor object from the holder");
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // ZkDomElementDescriptorHolder — file-kind guard (no IntelliJ services needed)
    // The holder is a real instance; it returns null early when the file is not a ZK file.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Feature: "ZkDomElementDescriptorProvider returns null for a tag in a plain XML file".
     * A real holder instance returns null when the containing file is not .zul / zk.xml /
     * lang-addon.xml. This early exit happens before any IntelliJ service is called.
     */
    @Test
    void holder_getDescriptor_returnsNull_forNonZkXmlFile() {
        Project project = mock(Project.class);
        XmlFile plainXmlFile = mock(XmlFile.class);
        XmlTag tag = mock(XmlTag.class);

        when(tag.getContainingFile()).thenReturn(plainXmlFile);
        // A name not matched by isZKFile / isZkConfigFile / isLangAddonFile
        when(plainXmlFile.getName()).thenReturn("pom.xml");

        ZkDomElementDescriptorHolder holder = new ZkDomElementDescriptorHolder(project);
        XmlElementDescriptor result = holder.getDescriptor(tag);

        assertNull(result,
                "Holder must return null for files that are not .zul / zk.xml / lang-addon.xml");
    }

    /**
     * A real holder returns null when the PSI file is not an {@code XmlFile} at all.
     * {@code ZulDomUtil.isZKFile()} first checks {@code instanceof XmlFile}; any other
     * type causes an early null return before IntelliJ services are needed.
     */
    @Test
    void holder_getDescriptor_returnsNull_forNonXmlPsiFile() {
        Project project = mock(Project.class);
        PsiFile nonXmlFile = mock(PsiFile.class); // NOT XmlFile
        XmlTag tag = mock(XmlTag.class);

        when(tag.getContainingFile()).thenReturn(nonXmlFile);

        ZkDomElementDescriptorHolder holder = new ZkDomElementDescriptorHolder(project);
        XmlElementDescriptor result = holder.getDescriptor(tag);

        assertNull(result,
                "Holder must return null when the PSI file is not an XmlFile");
    }

    /**
     * Regression test for cold-start "no suggestion" bug caused by stale ExternalResourceManager state.
     *
     * <p>Root cause: {@code clean} only deletes the {@code build/} directory, NOT the sandbox
     * ({@code .sandbox/config/}). The sandbox persists schema mappings across runs. If the user
     * previously ran the plugin with a different project (e.g., {@code SUPPORT/plugin-test}),
     * that wrong path remains in {@code ExternalResourceManager} when the next {@code runIde}
     * starts. {@code ZKProjectsManager.updateZulSchema()} fixes it via {@code invokeLater}, but
     * only after Maven initializes — which can be many seconds into the session.
     *
     * <p>This test verifies that {@code findSchemaFile()} falls back to the plugin's
     * classpath (the JAR always has the XSD) when {@code ExternalResourceManager} returns a
     * stale path that does not resolve to a valid schema file.
     */
    @Test
    void findSchemaFile_usesClasspathFallback_whenExternalResourceManagerHasStalePath() {
        Project project = mock(Project.class);
        ExternalResourceManager ermMock = mock(ExternalResourceManager.class);
        VirtualFile correctSchemaVF = mock(VirtualFile.class);

        // Stale path from a previous session in a different project — not an XSD file path
        when(ermMock.getResourceLocation(ZulSchemaProvider.ZUL_PROJECT_SCHEMA_URL, ""))
                .thenReturn("/Users/hawk/Documents/workspace/SUPPORT/plugin-test");

        ZkDomElementDescriptorHolder holder = new ZkDomElementDescriptorHolder(project);

        try (MockedStatic<ExternalResourceManager> ermStatic = mockStatic(ExternalResourceManager.class);
             MockedStatic<VfsUtil> vfsStatic = mockStatic(VfsUtil.class)) {

            ermStatic.when(ExternalResourceManager::getInstance).thenReturn(ermMock);
            // The stale path "/Users/hawk/.../plugin-test" has no "file:" prefix, so
            // URI.create() throws IllegalArgumentException (URI is not absolute).
            // Only the classpath URL reaches VfsUtil.findFileByURL().
            vfsStatic.when(() -> VfsUtil.findFileByURL(any(URL.class))).thenReturn(correctSchemaVF);

            VirtualFile result =
                    holder.findSchemaFile(ZkDomElementDescriptorHolder.FileKind.ZUL_FILE);

            assertNotNull(result,
                    "Classpath fallback must provide the schema VirtualFile when "
                            + "ExternalResourceManager holds a stale path from a previous session.");
            assertSame(correctSchemaVF, result);
        }
    }

    /**
     * Cold start: the bundled schema may not be reachable through the VFS on the first call. The
     * fallback must not remember that miss, or completion stays empty for the whole session.
     */
    @Test
    void findSchemaFile_withoutModule_retriesFallbackAfterMiss() {
        Project project = mock(Project.class);
        ExternalResourceManager ermMock = mock(ExternalResourceManager.class);
        VirtualFile schemaVF = mock(VirtualFile.class);
        when(ermMock.getResourceLocation(ZulSchemaProvider.ZUL_PROJECT_SCHEMA_URL, ""))
                .thenReturn(ZulSchemaProvider.ZUL_PROJECT_SCHEMA_URL);
        ZkDomElementDescriptorHolder holder = new ZkDomElementDescriptorHolder(project);

        try (MockedStatic<ExternalResourceManager> ermStatic = mockStatic(ExternalResourceManager.class);
             MockedStatic<VfsUtil> vfsStatic = mockStatic(VfsUtil.class)) {
            ermStatic.when(ExternalResourceManager::getInstance).thenReturn(ermMock);
            vfsStatic.when(() -> VfsUtil.findFileByURL(any(URL.class))).thenReturn(null, schemaVF);

            assertNull(holder.findSchemaFile(null, ZkDomElementDescriptorHolder.FileKind.ZUL_FILE));
            assertSame(schemaVF, holder.findSchemaFile(null, ZkDomElementDescriptorHolder.FileKind.ZUL_FILE));
        }
    }
}
