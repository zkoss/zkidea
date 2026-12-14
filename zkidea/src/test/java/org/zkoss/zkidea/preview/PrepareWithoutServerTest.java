package org.zkoss.zkidea.preview;

import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.zkoss.zkidea.preview.ZulPreviewServerService.PreviewRequest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #144: a prepare that ends without a server -- its target did not resolve, or the module has no ZK
 * jars -- leaves its pane on a card that shows no launcher, so the server the pane showed before is
 * no longer used and stops, as {@code IdleServerStopTest} requires for every other way a pane stops
 * using one. The outcome reaches the pane through {@code invokeLater}, hence a platform test; the
 * servers are Mockito stand-ins, so no process is spawned.
 */
public class PrepareWithoutServerTest extends BasePlatformTestCase {

    private final PreviewPane pane = new PreviewPane();
    private final List<PreviewResult> shown = new ArrayList<>();
    private ZulPreviewServerService service;
    private Path docroot;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        service = new ZulPreviewServerService(getProject());
        Disposer.register(getTestRootDisposable(), service);
        docroot = docroot();
    }

    public void testAPrepareWhoseTargetDidNotResolveStopsTheServerThePaneUsed() {
        ManagedPreviewServer server = serverFor(new PreviewRequest(pane, 1));
        PreviewResult failure = PreviewResult.error("no docroot for page.zul");

        service.endWithoutServer(new PreviewRequest(pane, 2), failure, shown::add);

        verify(server, times(1)).destroy();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals(List.of(failure), shown);
    }

    /** The ZK dependency was removed: the pane shows the "no ZK jars" card instead of a render. */
    public void testAPrepareThatFindsNothingToRenderStopsTheServerThePaneUsed() {
        ManagedPreviewServer server = serverFor(new PreviewRequest(pane, 1));

        service.endWithoutServer(new PreviewRequest(pane, 2), PreviewResult.noZkJars(), shown::add);

        verify(server, times(1)).destroy();
        ManagedPreviewServer next = serverFor(new PreviewRequest(pane, 3));
        verify(next, never()).destroy();
    }

    public void testAnOlderPrepareThatEndedWithoutAServerKeepsTheNewerServer() {
        ManagedPreviewServer server = serverFor(new PreviewRequest(pane, 2));

        service.endWithoutServer(new PreviewRequest(pane, 1), PreviewResult.noZkJars(), shown::add);

        verify(server, never()).destroy();
    }

    private ManagedPreviewServer serverFor(PreviewRequest request) {
        return service.serverFor(request, docroot, List.of(), PrepareWithoutServerTest::aliveServer);
    }

    /** A launcher still starting: it has not reported a port. */
    private static ManagedPreviewServer aliveServer() {
        ManagedPreviewServer server = mock(ManagedPreviewServer.class);
        when(server.isAlive()).thenReturn(true);
        when(server.portFuture()).thenReturn(new CompletableFuture<>());
        return server;
    }

    private static Path docroot() throws IOException {
        return FileUtil.createTempDirectory("preview-docroot", null, true).toPath();
    }
}
