package org.zkoss.zkidea.preview;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.zkoss.zkidea.preview.ZulPreviewServerService.PreviewRequest;

import javax.swing.JComponent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Issue #73: opening a {@code .zul} file creates the preview half of the split editor whether or
 * not the user ever looks at it (layout "Editor only", background tab, restored session), and the
 * constructor used to start the helper JVM straight away. The server must start only once the
 * preview pane is actually shown.
 */
class PreviewStartsOnlyWhenShownTest {

    private final Project project = mock(Project.class, Answers.RETURNS_DEEP_STUBS);
    private final ZulPreviewServerService server = mock(ZulPreviewServerService.class);
    private final VirtualFile file = mock(VirtualFile.class);

    PreviewStartsOnlyWhenShownTest() {
        when(project.getService(ZulPreviewServerService.class)).thenReturn(server);
    }

    @Test
    void creatingThePreviewEditorDoesNotStartTheServer() {
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(project, file);

        verify(server, never()).preparePreview(any(), any(), any());
        Disposer.dispose(editor);
    }

    @Test
    void showingThePreviewPaneStartsTheServerOnce() {
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(project, file);
        JComponent pane = editor.getComponent();

        fireShowingChanged(pane);
        fireShowingChanged(pane);

        verify(server, times(1)).preparePreview(any(), any(), any());
        Disposer.dispose(editor);
    }

    /**
     * #144: the service stops a launcher once no open pane uses it, so closing the tab must tell it
     * which pane closed: the one its prepares named.
     */
    @Test
    void closingThePreviewPaneReleasesThePaneItPreparedFor() {
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(project, file);
        fireShowingChanged(editor.getComponent());
        ArgumentCaptor<PreviewRequest> request = ArgumentCaptor.forClass(PreviewRequest.class);
        verify(server).preparePreview(any(), request.capture(), any());

        Disposer.dispose(editor);

        verify(server, times(1)).release(request.getValue().pane());
    }

    /** Simulates the pane becoming visible; headless AWT cannot realize a window, so the event reports a showing source. */
    private static void fireShowingChanged(JComponent pane) {
        JComponent showing = mock(JComponent.class);
        when(showing.isShowing()).thenReturn(true);
        HierarchyEvent event = mock(HierarchyEvent.class);
        when(event.getChangeFlags()).thenReturn((long) HierarchyEvent.SHOWING_CHANGED);
        when(event.getComponent()).thenReturn(showing);
        for (HierarchyListener listener : pane.getHierarchyListeners()) {
            listener.hierarchyChanged(event);
        }
    }
}
