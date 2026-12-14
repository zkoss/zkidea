package org.zkoss.zkidea.preview;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileCopyEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import com.intellij.task.ProjectTaskListener;
import com.intellij.task.ProjectTaskManager;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.EditorNotificationPanel;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.Alarm;
import com.intellij.util.messages.MessageBusConnection;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.update.MergingUpdateQueue;
import com.intellij.util.ui.update.Update;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.preview.ZulPreviewServerService.PreviewRequest;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.List;

/**
 * The preview half of the ZUL split editor (see {@link ZulPreviewFileEditorProvider}).
 *
 * <p>Renders the file through the helper JVM managed by {@link ZulPreviewServerService}
 * inside a {@link PreviewBrowser}, or shows an explanatory Swing panel when JCEF is
 * unavailable (R5), no ZK jars were found on the module classpath (R7), or the preview
 * server failed to start.
 *
 * <p><b>This class must name no JCEF type</b> -- not in a field, a signature, or a method body.
 * Since 2026.2 the JCEF classes belong to a bundled plugin that can be disabled, and before that
 * they were absent from any non-JetBrains boot runtime; a class that mentions them fails
 * <em>verification</em> where they are missing, which killed the whole {@code .zul} editor rather
 * than just the preview (issue #66). Everything JCEF lives behind {@link PreviewBrowser}, reached
 * only through {@link PreviewBrowserFactory#JCEF} once {@link JcefAvailability#probe()} says JCEF
 * is usable. {@code PreviewEditorLinkageTest} guards this by linking the class with the JCEF
 * packages hidden.
 *
 * <p>Teardown: the browser, the refresh {@link MergingUpdateQueue}, and the VFS
 * message-bus connection are all registered with {@code this} as their parent
 * {@link com.intellij.openapi.Disposable}, so the platform's
 * {@code Disposer.dispose(this)} (invoked when the tab closes, see
 * {@code FileEditorProvider.disposeEditor}) tears them down automatically. The preview server is
 * shared, so the pane only tells the service it has closed; the service stops the server once no
 * open pane uses it -- see {@link ZulPreviewServerService}'s class-level lifetime-policy comment.
 */
final class ZulPreviewFileEditor extends UserDataHolderBase implements FileEditor {

    private static final String CARD_LOADING = "loading";
    private static final String CARD_BROWSER = "browser";
    private static final String CARD_MESSAGE = "message";
    private static final String CARD_EXTERNAL = "external";

    private final Project project;
    private final VirtualFile file;
    private final JPanel component;
    private final CardLayout cardLayout;
    private final JTextArea messageArea;
    /** Non-null when the embedded browser (JCEF) is unavailable: the why + how-to-fix used by the
     * external-browser fallback card (P1). Null when JCEF is available. */
    private final JcefAvailability.Diagnosis jcefDiagnosis;
    private final PreviewBrowserFactory browsers;
    private final PropertyChangeSupport propertyChangeSupport = new PropertyChangeSupport(this);

    private PreviewBrowser browser;
    /** The external-browser card on show, replaced (not stacked) when the preview moves. */
    private JComponent externalCard;
    private volatile String previewUrl;
    /** The configuration files (VFS paths, see {@link PreviewResult#getConfigFiles}) whose changes
     * re-prepare this pane; empty until a target resolves. Kept across a re-prepare whose target did
     * not resolve, so the next change tries again. */
    private volatile List<String> configFiles = List.of();
    /** This pane to the server service, which stops a launcher once no open pane uses it (#144). */
    private final PreviewPane pane = new PreviewPane();
    /** Counts prepare requests (EDT only); an outcome from an older request than the newest is dropped. */
    private int prepareGeneration;
    private volatile boolean disposed;
    /** The render target (build tool / docroot layout / resolved ZK jars) of the last preview
     * attempt, for the GitHub report links. Null until a target resolves -- the reporter then
     * falls back to the plain plugin/IDE/OS/JDK block. */
    private volatile String reportEnvironment;
    /** The tab holding the last "View Rendered HTML" dump, closed before a new one opens. */
    private LightVirtualFile renderedHtmlDump;

    ZulPreviewFileEditor(@NotNull Project project, @NotNull VirtualFile file) {
        this(project, file, PreviewBrowserFactory.JCEF);
    }

    ZulPreviewFileEditor(@NotNull Project project, @NotNull VirtualFile file, @NotNull PreviewBrowserFactory browsers) {
        this.project = project;
        this.browsers = browsers;
        this.file = file;
        this.cardLayout = new CardLayout();
        this.component = new JPanel(cardLayout);

        this.messageArea = new JTextArea();
        messageArea.setEditable(false);
        messageArea.setLineWrap(true);
        messageArea.setWrapStyleWord(true);
        messageArea.setBorder(JBUI.Borders.empty(12));
        JBScrollPane messageScroll = new JBScrollPane(messageArea);
        messageScroll.setBorder(BorderFactory.createEmptyBorder());
        // Every "can't display preview" message offers a one-click GitHub report
        // (prefilled with the message + environment; the user reviews and submits).
        JPanel messagePanel = new JPanel(new BorderLayout());
        messagePanel.add(messageScroll, BorderLayout.CENTER);
        JPanel reportBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        reportBar.setBorder(JBUI.Borders.empty(4, 12, 8, 12));
        reportBar.add(new ActionLink("Report this issue on GitHub", (ActionListener) e ->
                PreviewIssueReporter.report("[Layout Preview] Cannot display preview",
                        messageArea.getText(), currentSource(), reportEnvironment)));
        messagePanel.add(reportBar, BorderLayout.SOUTH);
        component.add(messagePanel, CARD_MESSAGE);
        component.add(new JLabel("Starting ZK preview server…", SwingConstants.CENTER), CARD_LOADING);

        // When JCEF is unavailable we don't stop here: the preview server still renders over
        // localhost, so we start it anyway and offer an external-browser fallback once it's READY
        // (see startPreview). The diagnosis explains *why* the in-pane browser is missing (P1).
        this.jcefDiagnosis = browsers.unavailability();

        cardLayout.show(component, CARD_LOADING);
        MergingUpdateQueue refreshQueue = new MergingUpdateQueue(
                "ZulPreviewRefresh", 300, true, null, this, null, Alarm.ThreadToUse.POOLED_THREAD);
        installRefreshListener(refreshQueue);
        startPreviewWhenFirstShown();
    }

    /**
     * The split editor builds this half for every opened {@code .zul} file, even when the user
     * chose "Editor only" or the tab sits in the background -- so starting the helper JVM from the
     * constructor ran it for users who never look at a preview (issue #73). It starts the first
     * time the pane is actually showing instead.
     */
    private void startPreviewWhenFirstShown() {
        component.addHierarchyListener(new HierarchyListener() {
            @Override
            public void hierarchyChanged(HierarchyEvent event) {
                boolean showingChanged = (event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0;
                if (showingChanged && event.getComponent().isShowing()) {
                    component.removeHierarchyListener(this);
                    startPreview();
                }
            }
        });
    }

    /**
     * Asks for the preview, the first time the pane shows and again after each change to a
     * configuration file the launcher reads at startup (#81, #120), a finished build, or the stop of
     * the launcher it shows. Only the newest request's outcome is shown: a newer request can stop the
     * launcher an older one waits on, and the older one's error may arrive last.
     */
    private void startPreview() {
        int generation = ++prepareGeneration;
        PreviewRequest request = new PreviewRequest(pane, generation);
        ZulPreviewServerService.getInstance(project).preparePreview(file, request, result -> {
            if (!disposed && generation == prepareGeneration) {
                showResult(result);
            }
        });
    }

    private void showResult(PreviewResult result) {
        reportEnvironment = result.getEnvironment();
        if (!result.getConfigFiles().isEmpty()) {
            configFiles = result.getConfigFiles();
        }
        if (result.getStatus() != PreviewResult.Status.READY) {
            showMessage(result.getMessage());
            return;
        }
        String shownUrl = previewUrl;
        previewUrl = launcherOrigin(result.getPort()) + result.getRequestPath();
        if (jcefDiagnosis != null) {
            showExternalBrowserFallback(jcefDiagnosis, previewUrl);
        } else if (browser == null) {
            showRender(previewUrl);
        } else {
            updateRender(shownUrl);
        }
    }

    /**
     * Brings the existing browser up to date: the same URL means the same launcher, so the page is
     * reloaded as on a {@code .zul} save; a new URL means a new launcher (a saved {@code zk.xml}).
     * A finished build reloads too: a page that named a class the build has only now compiled renders.
     */
    private void updateRender(String shownUrl) {
        if (previewUrl.equals(shownUrl)) {
            browser.reload();
        } else {
            browser.load(previewUrl);
        }
        cardLayout.show(component, CARD_BROWSER);
    }

    /**
     * Puts the render in the pane. The browser is built through {@link PreviewBrowserFactory}, so
     * this method -- and therefore this class -- carries no JCEF type of its own (issue #66; see the
     * class comment).
     *
     * <p>Building it can still fail on an IDE where JCEF is present and reports itself supported:
     * the native side may not start. Nothing catches a throw from here otherwise -- this runs in
     * the {@code preparePreview} callback -- and the pane would sit on "Starting ZK preview
     * server…" forever with no message and no Report link, the same dead end {@code
     * wireResolveOutcome} closes for resolution failures. So a failure degrades to the same
     * external-browser card the other JCEF reasons use, carrying what actually failed.
     */
    private void showRender(String url) {
        try {
            browser = browsers.create(url, this::showRenderedHtml);
        } catch (Throwable failure) {
            showExternalBrowserFallback(JcefAvailability.initializationFailed(failure), url);
            return;
        }
        Disposer.register(this, browser);
        component.add(wrapWithHint(browser.getComponent()), CARD_BROWSER);
        cardLayout.show(component, CARD_BROWSER);
    }

    /**
     * JCEF is unavailable but the preview server started, so the render is reachable over
     * localhost: instead of a dead-end message, explain <em>why</em> the in-pane browser is
     * missing (the {@link JcefAvailability} diagnosis) and offer a one-click hand-off to the
     * system browser (P1). The GitHub report link mirrors the other can't-display cards.
     */
    private void showExternalBrowserFallback(JcefAvailability.Diagnosis diagnosis, String url) {
        JTextArea area = new JTextArea(diagnosis.getExplanation()
                + "\n\nThe preview is ready — you can open it in your system browser instead:");
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(JBUI.Borders.empty(12));
        JBScrollPane scroll = new JBScrollPane(area);
        scroll.setBorder(BorderFactory.createEmptyBorder());

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(scroll, BorderLayout.CENTER);
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 0));
        bar.setBorder(JBUI.Borders.empty(4, 12, 8, 12));
        bar.add(new ActionLink("Open preview in external browser", (ActionListener) e -> BrowserUtil.browse(url)));
        bar.add(new ActionLink("Report this issue on GitHub", (ActionListener) e ->
                PreviewIssueReporter.report("[Layout Preview] Cannot display preview",
                        area.getText(), currentSource(), reportEnvironment)));
        panel.add(bar, BorderLayout.SOUTH);

        if (externalCard != null) {
            component.remove(externalCard);
        }
        externalCard = panel;
        component.add(panel, CARD_EXTERNAL);
        cardLayout.show(component, CARD_EXTERNAL);
    }

    /**
     * Opens the render's live DOM markup as a read-only editor tab. An editor rather than a dialog
     * because the dump can be megabytes on one line -- which a {@code JTextArea} lays out very
     * badly -- and because it gets HTML highlighting and Ctrl+F for free. The previous dump is
     * closed first so repeated invocations don't pile up identically-named tabs.
     */
    private void showRenderedHtml(String html) {
        if (disposed || project.isDisposed()) {
            return;
        }
        FileEditorManager editors = FileEditorManager.getInstance(project);
        if (renderedHtmlDump != null) {
            editors.closeFile(renderedHtmlDump);
        }
        renderedHtmlDump = new LightVirtualFile(file.getNameWithoutExtension() + "-rendered.html",
                html != null ? html : "");
        renderedHtmlDump.setWritable(false);
        editors.openFile(renderedHtmlDump, true);
    }

    /**
     * Whether {@code url} points at the in-pane preview server (loopback) and so should load inside
     * the JCEF pane rather than being handed to the system browser. The host match requires an
     * authority boundary ({@code :}, {@code /}, or end-of-string) after the loopback host so a
     * look-alike such as {@code http://localhost.evil.example} is treated as external, not trusted
     * in-pane (review M3). {@code 127.0.0.1} is only ever used with an explicit port, so its {@code :}
     * is the boundary.
     */
    static boolean isLoopbackPreviewUrl(String url) {
        if (url == null) {
            return false;
        }
        return url.startsWith("http://127.0.0.1:")
                || isLoopbackHost(url, "http://localhost");
    }

    private static boolean isLoopbackHost(String url, String prefix) {
        if (!url.startsWith(prefix)) {
            return false;
        }
        if (url.length() == prefix.length()) {
            return true;
        }
        char next = url.charAt(prefix.length());
        return next == ':' || next == '/';
    }

    /**
     * Debounced (via {@code refreshQueue}) reload on save (AC-5): document-change-
     * without-save does not refresh in v1, only VFS content changes (i.e. after the
     * file is written to disk).
     *
     * <p>A saved, created, deleted or renamed configuration file the launcher reads at startup -- the
     * docroot's {@code WEB-INF/zk.xml} (#81) or a classpath directory's {@code metainfo/zk} file
     * (#120) -- goes through the same queue but prepares the preview again: only a new launcher shows
     * the change, and the service starts one only when the files' content changed. A finished build
     * does the same, because it may have rewritten such a file in an output directory without any VFS
     * event: a build does not have to refresh the VFS under its output roots, which are often
     * excluded from the project. So does the stop of the launcher whose page the pane shows
     * ({@link PreviewServerStoppedListener}), which may follow a change no pane saw.
     *
     * <p>Refreshes via {@code reload()} rather than {@code loadURL(previewUrl)}. The URL changes only
     * when the preview moves to a new launcher, so re-loading it is an ordinary same-URL navigation
     * that Chromium is free to answer out of its own cache -- and did: a live session was found
     * repainting the pre-edit render from {@code jcef_cache} while the server already had the new
     * one, and since the pane only refreshes on save, nothing would ever have corrected it. A
     * reload revalidates the page instead, while still letting the {@code /zkau/web/*} assets come
     * from cache. The launcher also marks the page {@code no-store} (see {@code PreviewHttpServer});
     * both ends are fixed because either one alone leaves the pane's correctness resting on
     * browser-cache heuristics.
     */
    private void installRefreshListener(MergingUpdateQueue refreshQueue) {
        MessageBusConnection connection = project.getMessageBus().connect(this);
        connection.subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override
            public void after(@NotNull List<? extends VFileEvent> events) {
                List<String> watched = configFiles;
                for (VFileEvent event : events) {
                    if (touchesAnyFile(watched, event)) {
                        queueReprepare(refreshQueue);
                    } else if (event instanceof VFileContentChangeEvent && file.equals(event.getFile())) {
                        refreshQueue.queue(Update.create("zul-preview-reload", () ->
                                ApplicationManager.getApplication().invokeLater(() -> {
                                    if (browser != null && previewUrl != null) {
                                        browser.reload();
                                    }
                                })));
                    }
                }
            }
        });
        connection.subscribe(ProjectTaskListener.TOPIC, new ProjectTaskListener() {
            @Override
            public void finished(@NotNull ProjectTaskManager.Result result) {
                // Starting a launcher for a pane that was never shown is what #73 removed.
                if (hasResolvedTarget()) {
                    queueReprepare(refreshQueue);
                }
            }
        });
        connection.subscribe(PreviewServerStoppedListener.TOPIC, (PreviewServerStoppedListener) port -> {
            if (showsLauncherOn(port)) {
                queueReprepare(refreshQueue);
            }
        });
    }

    /**
     * Whether the page this pane last prepared is served by the launcher on {@code port}. Compared as
     * text: the request path is not URL-encoded, so a file name with a space is not a valid URI.
     */
    private boolean showsLauncherOn(int port) {
        String url = previewUrl;
        return url != null && url.startsWith(launcherOrigin(port) + "/");
    }

    /** The launcher on {@code port}; a preview URL is this followed by the request path. */
    private static String launcherOrigin(int port) {
        return "http://localhost:" + port;
    }

    private boolean hasResolvedTarget() {
        return !configFiles.isEmpty();
    }

    /** Every trigger shares one update, so triggers within the debounce prepare once. */
    private void queueReprepare(MergingUpdateQueue refreshQueue) {
        refreshQueue.queue(Update.create("config-reprepare", () ->
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (!disposed) {
                        startPreview();
                    }
                })));
    }

    /**
     * Whether {@code event} can change the file at {@code path} (a VFS path, {@code /} separators):
     * it writes, creates, deletes, renames, moves or copies that file or a directory above it. A
     * rename or move counts from either side: moving {@code zk.xml} away removes it, moving one in
     * brings it back. A copy counts only at its destination; its source is left as it was.
     */
    static boolean touchesFile(String path, VFileEvent event) {
        return touchesAnyFile(List.of(path), event);
    }

    /** As {@link #touchesFile}, for several files; the event's paths are worked out once. */
    private static boolean touchesAnyFile(List<String> paths, VFileEvent event) {
        return changedPaths(event).stream()
                .anyMatch(changed -> paths.stream().anyMatch(path -> isSameOrAbove(changed, path)));
    }

    private static List<String> changedPaths(VFileEvent event) {
        if (event instanceof VFilePropertyChangeEvent change) {
            return change.isRename() ? List.of(change.getOldPath(), change.getNewPath()) : List.of();
        }
        if (event instanceof VFileMoveEvent move) {
            return List.of(move.getOldPath(), move.getNewPath());
        }
        boolean changesPath = event instanceof VFileContentChangeEvent || event instanceof VFileCreateEvent
                || event instanceof VFileDeleteEvent || event instanceof VFileCopyEvent;
        return changesPath ? List.of(event.getPath()) : List.of();
    }

    private static boolean isSameOrAbove(String changed, String path) {
        return path.equals(changed) || path.startsWith(changed + "/");
    }

    /**
     * Pins the M-3 first-run hint above the render, so a first-paint layout with
     * placeholder binding values is not read as a broken app. Skipped once the user has
     * dismissed it (persisted application-wide -- see {@link LayoutPreviewHint}).
     */
    private JComponent wrapWithHint(JComponent renderComponent) {
        if (LayoutPreviewHint.isDismissed()) {
            return renderComponent;
        }
        JPanel wrapper = new JPanel(new BorderLayout());
        EditorNotificationPanel banner = new EditorNotificationPanel(EditorNotificationPanel.Status.Info);
        banner.text(LayoutPreviewHint.TEXT);
        banner.createActionLabel("Got it", () -> {
            LayoutPreviewHint.dismiss();
            wrapper.remove(banner);
            wrapper.revalidate();
            wrapper.repaint();
        });
        wrapper.add(banner, BorderLayout.NORTH);
        wrapper.add(renderComponent, BorderLayout.CENTER);
        return wrapper;
    }

    /** The previewed file's current text (as loaded in the editor), for the issue report's
     * source block; {@code null} if no document is available. */
    private String currentSource() {
        try {
            Document document = FileDocumentManager.getInstance().getDocument(file);
            return document != null ? document.getText() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void showMessage(String text) {
        messageArea.setText(text);
        cardLayout.show(component, CARD_MESSAGE);
    }

    @Override
    public @NotNull JComponent getComponent() {
        return component;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return browser != null ? browser.getComponent() : component;
    }

    @Override
    public @NotNull String getName() {
        return "Layout Preview";
    }

    @Override
    public void setState(@NotNull FileEditorState state) {
        // No persisted state (v1): the preview always reflects the current file.
    }

    @Override
    public boolean isModified() {
        return false;
    }

    @Override
    public boolean isValid() {
        return file.isValid();
    }

    @Override
    public void addPropertyChangeListener(@NotNull PropertyChangeListener listener) {
        propertyChangeSupport.addPropertyChangeListener(listener);
    }

    @Override
    public void removePropertyChangeListener(@NotNull PropertyChangeListener listener) {
        propertyChangeSupport.removePropertyChangeListener(listener);
    }

    @Override
    public void dispose() {
        // See the class Javadoc: child resources are torn down via Disposer parenting.
        disposed = true;
        // A pane that never prepared has no server to release, and must not create the service (#73).
        boolean prepared = prepareGeneration > 0;
        if (prepared && !project.isDisposed()) {
            ZulPreviewServerService.getInstance(project).release(pane);
        }
    }
}
