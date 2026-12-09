package org.zkoss.zkidea.preview;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileCopyEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * #81: an open preview follows a saved {@code WEB-INF/zk.xml}. The pane re-prepares only for an
 * event on its own docroot's {@code zk.xml}: one that writes, creates, deletes, renames, moves or
 * copies that file, or creates, deletes, renames, moves or copies a directory holding it.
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
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, create(DOCROOT + "/WEB-INF", "zk.xml")));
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
    void movingTheDocrootZkXmlAwayOrBackMatches() {
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, new VFileMoveEvent(null, file(ZK_XML), file(DOCROOT))),
                "moving zk.xml out of WEB-INF removes it");
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML,
                        new VFileMoveEvent(null, file(DOCROOT + "/zk.xml"), file(DOCROOT + "/WEB-INF"))),
                "moving a zk.xml into WEB-INF brings one in");
    }

    @Test
    void copyingAZkXmlIntoWebInfMatches() {
        VFileEvent copy = new VFileCopyEvent(null, file("/work/template/zk.xml"), file(DOCROOT + "/WEB-INF"),
                "zk.xml");

        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, copy));
    }

    @Test
    void deletingRenamingOrMovingWebInfItselfMatches() {
        String webInf = DOCROOT + "/WEB-INF";
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, new VFileDeleteEvent(null, file(webInf), false)),
                "deleting WEB-INF deletes its zk.xml");
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, rename(webInf, "WEB-INF.bak")),
                "renaming WEB-INF away removes its zk.xml");
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, new VFileMoveEvent(null, file(webInf), file("/work"))),
                "moving WEB-INF away removes its zk.xml");
    }

    @Test
    void creatingOrCopyingAWebInfDirectoryMatches() {
        VFileEvent create = create(DOCROOT, "WEB-INF");
        VFileEvent copy = new VFileCopyEvent(null, file("/work/template/WEB-INF"), file(DOCROOT), "WEB-INF");

        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, create));
        assertTrue(ZulPreviewFileEditor.touchesFile(ZK_XML, copy));
    }

    @Test
    void aSiblingDirectoryWithACommonPrefixDoesNotMatch() {
        assertFalse(ZulPreviewFileEditor.touchesFile(ZK_XML,
                new VFileDeleteEvent(null, file(DOCROOT + "/WEB-IN"), false)));
        assertFalse(ZulPreviewFileEditor.touchesFile(ZK_XML,
                new VFileDeleteEvent(null, file(DOCROOT + "/WEB-INF/lib"), false)));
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

    /**
     * A stand-in: the real event's constructor reaches {@code VirtualFileManager}, which needs a
     * running {@code Application}, so this plain JUnit test would pass only after a platform test
     * had started one in the same JVM.
     */
    private static VFileEvent create(String parentPath, String childName) {
        VFileCreateEvent create = mock(VFileCreateEvent.class);
        when(create.getPath()).thenReturn(parentPath + "/" + childName);
        return create;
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
