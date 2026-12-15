package org.zkoss.zkidea.preview;

import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.mockito.ArgumentCaptor;
import org.zkoss.zkidea.preview.ZulPreviewServerService.PreviewRequest;

import javax.swing.JComponent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #144: the service stops a launcher once no open pane uses it, so closing the preview tab must tell
 * it which pane closed: the one its prepares named. The pane finds the service through the fixture
 * project; the service is a stand-in that records the calls, and what it does on release is
 * {@code IdleServerStopTest}'s subject.
 */
public class PreviewPaneReleaseTest extends BasePlatformTestCase {

    public void testClosingThePreviewReleasesThePaneItPreparedFor() {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        ZulPreviewServerService service = mock(ZulPreviewServerService.class);
        ServiceContainerUtil.replaceService(getProject(), ZulPreviewServerService.class, service,
                getTestRootDisposable());
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        ArgumentCaptor<PreviewRequest> request = ArgumentCaptor.forClass(PreviewRequest.class);
        verify(service).preparePreview(any(), request.capture(), any());

        Disposer.dispose(editor);

        verify(service, times(1)).release(request.getValue().pane());
    }

    /** Simulates the pane becoming visible; headless AWT cannot realize a window (see PreviewStartsOnlyWhenShownTest). */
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
