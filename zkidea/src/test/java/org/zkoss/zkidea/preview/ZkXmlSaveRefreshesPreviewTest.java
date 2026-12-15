package org.zkoss.zkidea.preview;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.task.ProjectTaskListener;
import com.intellij.task.ProjectTaskManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.TimeoutUtil;
import com.intellij.util.ui.UIUtil;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * #81: saving the docroot's {@code WEB-INF/zk.xml} makes an open preview pane prepare its
 * preview again, through the real VFS events and the pane's own debounce queue, with no reopening.
 * #120: so does saving a classpath directory's {@code metainfo/zk/zk.xml}, and so does a finished
 * build, which may have rewritten such a file in an output directory the VFS does not follow.
 * The service is a stand-in that answers each prepare with a new port, as a new launcher would.
 *
 * <p>JCEF is unavailable headlessly, so the pane either shows its external-browser card or, where a
 * test hands it a stand-in {@link PreviewBrowserFactory}, records what it asks of the browser.
 * Whether JCEF itself shows the new page stays a manual {@code runIde} check
 * ({@code doc/zk-xml-preview-manual-test.md} M2).
 */
public class ZkXmlSaveRefreshesPreviewTest extends BasePlatformTestCase {

    private static final int WAIT_SECONDS = 10;
    private static final int FIRST_PORT = 40000;
    /** Longer than the pane's 300 ms debounce, for the test that expects no prepare at all. */
    private static final long QUIET_MILLIS = 1500;
    private static final long DISPATCH_INTERVAL_MILLIS = 50;

    public void testSavingTheDocrootZkXmlPreparesTheOpenPreviewAgain() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        VirtualFile zkXml = myFixture.addFileToProject("WEB-INF/zk.xml", "<zk/>").getVirtualFile();
        AtomicInteger prepares = answerPreparesWithANewPort(List.of(zkXml.getPath()));

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        assertEquals(1, prepares.get());

        WriteAction.runAndWait(() -> VfsUtil.saveText(zkXml, "<zk><desktop-config/></zk>"));

        PlatformTestUtil.waitWithEventsDispatching(
                "saving WEB-INF/zk.xml must prepare the open preview again", () -> prepares.get() == 2, WAIT_SECONDS);
    }

    /**
     * The followed files come from the production {@code watchedConfigFiles} over a real compiled-output
     * directory on disk: the light fixture's in-memory files are not directories the launcher
     * classpath keeps.
     */
    public void testSavingAClasspathZkXmlPreparesTheOpenPreviewAgain() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        Path root = FileUtil.createTempDirectory("zk120", null, true).toPath().toRealPath();
        Path classes = root.resolve("classes");
        Path classpathZkXmlPath = classes.resolve("metainfo/zk/zk.xml");
        Files.createDirectories(classpathZkXmlPath.getParent());
        Files.writeString(classpathZkXmlPath, "<zk><config-name>a</config-name></zk>", StandardCharsets.UTF_8);
        VirtualFile classpathZkXml = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(classpathZkXmlPath);
        List<File> launcherClasspath = ZulPreviewServerService.launcherClasspath(
                List.of(), List.of(classes.toString()), List.of());
        AtomicInteger prepares = answerPreparesWithANewPort(
                ZulPreviewServerService.watchedConfigFiles(root.resolve("webapp"), launcherClasspath));

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        assertEquals(1, prepares.get());

        WriteAction.runAndWait(() -> VfsUtil.saveText(classpathZkXml, "<zk><config-name>changed</config-name></zk>"));

        PlatformTestUtil.waitWithEventsDispatching(
                "saving a classpath metainfo/zk/zk.xml must prepare the open preview again",
                () -> prepares.get() == 2, WAIT_SECONDS);
    }

    public void testAFinishedBuildPreparesTheOpenPreviewAgain() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        AtomicInteger prepares = answerPreparesWithANewPort(List.of("/src/WEB-INF/zk.xml"));

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        assertEquals(1, prepares.get());

        publishBuildFinished();

        PlatformTestUtil.waitWithEventsDispatching(
                "a finished build must prepare the open preview again", () -> prepares.get() == 2, WAIT_SECONDS);
    }

    /** A pane that was never shown has no launcher, and a build must not start one (#73). */
    public void testAFinishedBuildDoesNotStartAPreviewThatWasNeverShown() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        AtomicInteger prepares = answerPreparesWithANewPort(List.of("/src/WEB-INF/zk.xml"));
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul);
        Disposer.register(getTestRootDisposable(), editor);

        publishBuildFinished();

        dispatchEventsFor(QUIET_MILLIS);
        assertEquals("a build must not start the preview of a pane that was never shown", 0, prepares.get());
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
        pending.get(0).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withConfigFiles(List.of(zkXml.getPath())));
        saveAndAwaitPrepare(zkXml, "<zk><desktop-config/></zk>", pending, 2);
        saveAndAwaitPrepare(zkXml, "<zk/>", pending, 3);

        pending.get(2).accept(PreviewResult.ready(FIRST_PORT + 2, "/index.zul")
                .withConfigFiles(List.of(zkXml.getPath())));
        pending.get(1).accept(PreviewResult.error("launcher exited before it reported a port")
                .withConfigFiles(List.of(zkXml.getPath())));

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
        pending.get(0).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withConfigFiles(List.of(zkXml.getPath())));
        saveAndAwaitPrepare(zkXml, "<zk><desktop-config/></zk>", pending, 2);
        pending.get(1).accept(PreviewResult.error("launcher exited before it reported a port"));

        assertTrue("a failed re-prepare must show the error card",
                visibleText(editor.getComponent()).contains("failed to start"));
        saveAndAwaitPrepare(zkXml, "<zk/>", pending, 3);
    }

    /**
     * After a re-prepare, the same URL means the same launcher, so the open page is reloaded; a new
     * URL means a new launcher, and the existing browser is pointed at it rather than rebuilt.
     */
    public void testAReprepareReloadsTheSameUrlAndLoadsANewOne() throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        VirtualFile zkXml = myFixture.addFileToProject("WEB-INF/zk.xml", "<zk/>").getVirtualFile();
        List<Consumer<PreviewResult>> pending = holdPrepares();
        RecordingBrowsers browsers = new RecordingBrowsers();

        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul, browsers);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        pending.get(0).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withConfigFiles(List.of(zkXml.getPath())));
        saveAndAwaitPrepare(zkXml, "<zk><desktop-config/></zk>", pending, 2);
        pending.get(1).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withConfigFiles(List.of(zkXml.getPath())));
        saveAndAwaitPrepare(zkXml, "<zk/>", pending, 3);
        pending.get(2).accept(PreviewResult.ready(FIRST_PORT + 1, "/index.zul")
                .withConfigFiles(List.of(zkXml.getPath())));

        assertEquals(List.of("create http://localhost:" + FIRST_PORT + "/index.zul", "reload",
                "load http://localhost:" + (FIRST_PORT + 1) + "/index.zul"), browsers.calls);
    }

    /**
     * A build that leaves the launcher as it was still reloads the page: a class the page names may only
     * now be compiled, and the launcher does not remember that it was missing.
     */
    public void testAFinishedBuildThatKeepsTheLauncherReloadsThePage() throws Exception {
        List<String> calls = buildAndAnswerReady(FIRST_PORT);

        assertEquals(List.of("create http://localhost:" + FIRST_PORT + "/index.zul", "reload"), calls);
    }

    public void testAFinishedBuildThatStartsANewLauncherLoadsItsPage() throws Exception {
        List<String> calls = buildAndAnswerReady(FIRST_PORT + 1);

        assertEquals(List.of("create http://localhost:" + FIRST_PORT + "/index.zul",
                "load http://localhost:" + (FIRST_PORT + 1) + "/index.zul"), calls);
    }

    /**
     * Finding A of the #120 review: a jar replaced in place moves the key with no event any pane follows,
     * so a third tab's first prepare stops the launcher two open panes still show. Told which launcher
     * stopped, a pane showing it prepares again and loads the new launcher's page; a pane showing
     * another launcher is left alone. The names hold a space because the request path is not URL-encoded.
     */
    public void testAStoppedLauncherPreparesOnlyThePanesThatShowIt() throws Exception {
        VirtualFile shownZul = myFixture.addFileToProject("my page.zul", "<zk/>").getVirtualFile();
        VirtualFile otherZul = myFixture.addFileToProject("other page.zul", "<zk/>").getVirtualFile();
        Map<String, Integer> portByFile = new ConcurrentHashMap<>(
                Map.of("my page.zul", FIRST_PORT, "other page.zul", FIRST_PORT + 1));
        Map<String, AtomicInteger> preparesByFile = answerPreparesFrom(portByFile);
        RecordingBrowsers shownBrowsers = showPane(shownZul);
        RecordingBrowsers otherBrowsers = showPane(otherZul);

        portByFile.put("my page.zul", FIRST_PORT + 2);
        ApplicationManager.getApplication().executeOnPooledThread(() -> getProject().getMessageBus()
                .syncPublisher(PreviewServerStoppedListener.TOPIC).stopped(FIRST_PORT)).get();

        PlatformTestUtil.waitWithEventsDispatching("a pane showing the stopped launcher must prepare again",
                () -> preparesByFile.get("my page.zul").get() == 2, WAIT_SECONDS);
        dispatchEventsFor(QUIET_MILLIS);
        assertEquals(List.of("create http://localhost:" + FIRST_PORT + "/my page.zul",
                "load http://localhost:" + (FIRST_PORT + 2) + "/my page.zul"), shownBrowsers.calls);
        assertEquals("a pane showing another launcher must not prepare again",
                1, preparesByFile.get("other page.zul").get());
        assertEquals(List.of("create http://localhost:" + (FIRST_PORT + 1) + "/other page.zul"),
                otherBrowsers.calls);
    }

    private RecordingBrowsers showPane(VirtualFile zul) {
        RecordingBrowsers browsers = new RecordingBrowsers();
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul, browsers);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        return browsers;
    }

    /** Answers each prepare at once on the port {@code portByFile} holds for the file, counting prepares per file. */
    @SuppressWarnings("unchecked")
    private Map<String, AtomicInteger> answerPreparesFrom(Map<String, Integer> portByFile) {
        ZulPreviewServerService service = mock(ZulPreviewServerService.class);
        Map<String, AtomicInteger> preparesByFile = new ConcurrentHashMap<>();
        portByFile.keySet().forEach(name -> preparesByFile.put(name, new AtomicInteger()));
        doAnswer(invocation -> {
            String name = ((VirtualFile) invocation.getArgument(0)).getName();
            preparesByFile.get(name).incrementAndGet();
            ((Consumer<PreviewResult>) invocation.getArgument(2)).accept(PreviewResult
                    .ready(portByFile.get(name), "/" + name).withConfigFiles(List.of("/src/WEB-INF/zk.xml")));
            return null;
        }).when(service).preparePreview(any(), any(), any());
        ServiceContainerUtil.replaceService(getProject(), ZulPreviewServerService.class, service,
                getTestRootDisposable());
        return preparesByFile;
    }

    /** Shows the pane on a launcher at {@link #FIRST_PORT}, finishes a build, and answers it with {@code port}. */
    private List<String> buildAndAnswerReady(int port) throws Exception {
        VirtualFile zul = myFixture.addFileToProject("index.zul", "<zk/>").getVirtualFile();
        List<String> configFiles = List.of("/src/WEB-INF/zk.xml");
        List<Consumer<PreviewResult>> pending = holdPrepares();
        RecordingBrowsers browsers = new RecordingBrowsers();
        ZulPreviewFileEditor editor = new ZulPreviewFileEditor(getProject(), zul, browsers);
        Disposer.register(getTestRootDisposable(), editor);
        fireShowingChanged(editor.getComponent());
        pending.get(0).accept(PreviewResult.ready(FIRST_PORT, "/index.zul").withConfigFiles(configFiles));

        publishBuildFinished();
        PlatformTestUtil.waitWithEventsDispatching(
                "a finished build must prepare the open preview again", () -> pending.size() == 2, WAIT_SECONDS);
        pending.get(1).accept(PreviewResult.ready(port, "/index.zul").withConfigFiles(configFiles));
        return browsers.calls;
    }

    /** A usable embedded browser that records each call the pane makes on it. */
    private static final class RecordingBrowsers implements PreviewBrowserFactory {
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Override
        public JcefAvailability.Diagnosis unavailability() {
            return null;
        }

        @Override
        public PreviewBrowser create(String url, Consumer<String> onRenderedHtml) {
            calls.add("create " + url);
            return new PreviewBrowser() {
                private final JComponent component = new JPanel();

                @Override
                public JComponent getComponent() {
                    return component;
                }

                @Override
                public void reload() {
                    calls.add("reload");
                }

                @Override
                public void load(String newUrl) {
                    calls.add("load " + newUrl);
                }

                @Override
                public void dispose() {
                }
            };
        }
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
        doAnswer(invocation -> pending.add((Consumer<PreviewResult>) invocation.getArgument(2)))
                .when(service).preparePreview(any(), any(), any());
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

    private void publishBuildFinished() {
        getProject().getMessageBus().syncPublisher(ProjectTaskListener.TOPIC)
                .finished(mock(ProjectTaskManager.Result.class));
    }

    private static void dispatchEventsFor(long millis) {
        long end = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < end) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            TimeoutUtil.sleep(DISPATCH_INTERVAL_MILLIS);
        }
    }

    @SuppressWarnings("unchecked")
    private AtomicInteger answerPreparesWithANewPort(List<String> configFiles) {
        ZulPreviewServerService service = mock(ZulPreviewServerService.class);
        AtomicInteger prepares = new AtomicInteger();
        doAnswer(invocation -> {
            int port = FIRST_PORT + prepares.incrementAndGet();
            ((Consumer<PreviewResult>) invocation.getArgument(2))
                    .accept(PreviewResult.ready(port, "/index.zul").withConfigFiles(configFiles));
            return null;
        }).when(service).preparePreview(any(), any(), any());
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
