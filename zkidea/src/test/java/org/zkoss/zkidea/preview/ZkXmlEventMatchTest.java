package org.zkoss.zkidea.preview;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * #81 D20: an open preview follows a saved {@code WEB-INF/zk.xml}. The pane re-prepares only for an
 * event on its own docroot's {@code zk.xml}: one that writes, creates, deletes or renames that file.
 * The paths are in VFS form ({@code /} separators), the form {@link VFileEvent#getPath()} reports.
 */
class ZkXmlEventMatchTest {

    private static final String DOCROOT = "/work/app/src/main/webapp";
    private static final String ZK_XML = DOCROOT + "/WEB-INF/zk.xml";

    @Test
    void savingTheDocrootZkXmlMatches() {
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, contentChange(ZK_XML)));
    }

    @Test
    void creatingTheDocrootZkXmlMatches() {
        VFileEvent create = new VFileCreateEvent(null, file(DOCROOT + "/WEB-INF"), "zk.xml",
                false, null, null, false, null);

        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, create));
    }

    @Test
    void deletingTheDocrootZkXmlMatches() {
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, new VFileDeleteEvent(null, file(ZK_XML), false)));
    }

    @Test
    void renamingTheDocrootZkXmlAwayOrBackMatches() {
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, rename(ZK_XML, "zk.xml.bak")),
                "renaming zk.xml away removes it, like a delete");
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, rename(ZK_XML + ".bak", "zk.xml")),
                "renaming a file to zk.xml brings it back, like a create");
    }

    @Test
    void anotherDocrootsZkXmlDoesNotMatch() {
        assertFalse(ZulPreviewFileEditor.touchesFile(ZK_XML,
                contentChange("/work/other/src/main/webapp/WEB-INF/zk.xml")));
    }

    @Test
    void aSameNamedFileElsewhereDoesNotMatch() {
        assertFalse(ZulPreviewFileEditor.touchesFile(ZK_XML, contentChange(DOCROOT + "/zk.xml")));
        assertFalse(ZulPreviewFileEditor.touchesFile(ZK_XML,
                contentChange("/work/app/src/main/resources/metainfo/zk/zk.xml")));
    }

    @Test
    void aNonRenamePropertyChangeDoesNotMatch() {
        VFileEvent writable = new VFilePropertyChangeEvent(null, file(ZK_XML),
                VirtualFile.PROP_WRITABLE, true, false, false);

        assertFalse(ZulPreviewFileEditor.touchesFile(ZK_XML, writable));
    }

    private static VFileEvent contentChange(String path) {
        return new VFileContentChangeEvent(null, file(path), 0, 1, false);
    }

    private static VFileEvent rename(String path, String newName) {
        return new VFilePropertyChangeEvent(null, file(path), VirtualFile.PROP_NAME,
                path.substring(path.lastIndexOf('/') + 1), newName, false);
    }

    private static VirtualFile file(String path) {
        VirtualFile file = mock(VirtualFile.class);
        when(file.getPath()).thenReturn(path);
        when(file.getName()).thenReturn(path.substring(path.lastIndexOf('/') + 1));
        int slash = path.lastIndexOf('/');
        if (slash > 0) {
            VirtualFile parent = mock(VirtualFile.class);
            when(parent.getPath()).thenReturn(path.substring(0, slash));
            when(file.getParent()).thenReturn(parent);
        }
        return file;
    }
}
