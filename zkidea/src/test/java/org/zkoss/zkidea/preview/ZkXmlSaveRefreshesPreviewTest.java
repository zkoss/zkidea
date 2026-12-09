package org.zkoss.zkidea.preview;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;

import javax.swing.JComponent;
import javax.swing.JTextArea;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * #81 D20: saving the docroot's {@code WEB-INF/zk.xml} makes an open preview pane prepare its
 * preview again, through the real VFS events and the pane's own debounce queue, with no reopening.
 * The service is a stand-in that answers each prepare with a new port, as a new launcher would.
 *
 * <p>The JCEF browser itself is unavailable headlessly, so the pane here shows its external-browser
 * card; whether a new URL reaches the embedded browser stays a manual {@code runIde} check
 * ({@code doc/zk-xml-preview-manual-test.md} M2).
 */
public class ZkXmlSaveRefreshesPreviewTest extends BasePlatformTestCase {

    private static final int WAIT_SECONDS = 10;
    private static final int FIRST_PORT = 40000;

    public void testSavingTheDocrootZkXmlPreparesTheOpenPreviewAgain() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        VirtualFile zkXml = myFixture.addFileToProject("WEB-INF/zk.xml", "<zk/>").getVirtualFile();
        AtomicInteger prepares = answerPreparesWithANewPort(zkXml.getPath());

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        assertEquals(1, prepares.get());

        WriteAction.runAndWait(() -> VfsUtil.saveText(zkXml, "<zk><desktop-config/></zk>"));

        PlatformTestUtil.waitWithEventsDispatching(
                "saving WEB-INF/zk.xml must prepare the open preview again", () -> prepares.get() == 2, WAIT_SECONDS);
    }

    /**
     * Two quick saves leave two prepares in flight. The second one stops the launcher the first one
     * was waiting on, so the first one ends in an error, and that error may arrive last. The pane
     * must keep the newest outcome, not the last to arrive.
     */
    public void testALateOutcomeOfAnEarlierPrepareDoesNotReplaceTheNewestOne() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        VirtualFile zkXml = myFixture.addFileToProject("WEB-INF/zk.xml", "<zk/>").getVirtualFile();
        List<Consumer<PreviewResult>> pending = holdPrepares();

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        pending.get(0).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withZkXml(zkXml.getPath()));
        saveAndAwaitPrepare(zkXml, "<zk><desktop-config/></zk>", pending, 2);
        saveAndAwaitPrepare(zkXml, "<zk/>", pending, 3);

        pending.get(2).accept(PreviewResult.ready(FIRST_PORT + 2, "/index.zul").withZkXml(zkXml.getPath()));
        pending.get(1).accept(PreviewResult.error("launcher exited before it reported a port")
                .withZkXml(zkXml.getPath()));

        assertFalse("the superseded prepare's error must not replace the newest render",
                visibleText(editor.getComponent()).contains("failed to start"));
    }

    /** A re-prepare that fails shows the error card, and the pane keeps following zk.xml after it. */
    public void testAFailedReprepareShowsTheErrorAndTheNextSaveTriesAgain() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        VirtualFile zkXml = myFixture.addFileToProject("WEB-INF/zk.xml", "<zk/>").getVirtualFile();
        List<Consumer<PreviewResult>> pending = holdPrepares();

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        pending.get(0).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withZkXml(zkXml.getPath()));
        saveAndAwaitPrepare(zkXml, "<zk><desktop-config/></zk>", pending, 2);
        pending.get(1).accept(PreviewResult.error("launcher exited before it reported a port"));

        assertTrue("a failed re-prepare must show the error card",
                visibleText(editor.getComponent()).contains("failed to start"));
        saveAndAwaitPrepare(zkXml, "<zk/>", pending, 3);
    }

    private static void saveAndAwaitPrepare(VirtualFile zkXml, String content,
                                            List<Consumer<PreviewResult>> pending, int expected) throws Exception {
        WriteAction.runAndWait(() -> VfsUtil.saveText(zkXml, content));
        PlatformTestUtil.waitWithEventsDispatching(
                "saving WEB-INF/zk.xml must prepare the open preview again", () -> pending.size() == expected,
                WAIT_SECONDS);
    }

    @SuppressWarnings("unchecked")
    private List<Consumer<PreviewResult>> holdPrepares() {
        ZulPreviewServerService service = mock(ZulPreviewServerService.class);
        List<Consumer<PreviewResult>> pending = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> pending.add((Consumer<PreviewResult>) invocation.getArgument(1)))
                .when(service).preparePreview(any(), any());
        ServiceContainerUtil.replaceService(getProject(), ZulPreviewServerService.class, service,
                getTestRootDisposable());
        return pending;
    }

    /** The text of every text area on the card the pane currently shows. */
    private static String visibleText(Container pane) {
        StringBuilder text = new StringBuilder();
        for (Component child : pane.getComponents()) {
            if (child.isVisible()) {
                for (JTextArea area : UIUtil.findComponentsOfType((JComponent) child, JTextArea.class)) {
                    text.append(area.getText()).append('\n');
                }
            }
        }
        return text.toString();
    }

    @SuppressWarnings("unchecked")
    private AtomicInteger answerPreparesWithANewPort(String zkXmlPath) {
        ZulPreviewServerService service = mock(ZulPreviewServerService.class);
        AtomicInteger prepares = new AtomicInteger();
        doAnswer(invocation -> {
            int port = FIRST_PORT + prepares.incrementAndGet();
            ((Consumer<PreviewResult>) invocation.getArgument(1))
                    .accept(PreviewResult.ready(port, "/index.zul").withZkXml(zkXmlPath));
            return null;
        }).when(service).preparePreview(any(), any());
        ServiceContainerUtil.replaceService(getProject(), ZulPreviewServerService.class, service,
                getTestRootDisposable());
        return prepares;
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
