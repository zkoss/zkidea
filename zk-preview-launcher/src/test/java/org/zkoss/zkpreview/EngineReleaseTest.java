package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #142: a render engine releases what ZK starts for it. Each render runs over its own mock
 * session, and ZK 10+ gives every session a desktop cache whose cleaner is a non-daemon
 * {@code Timer} thread; the preview runs in a long-lived process, so a render must end its
 * session, and closing the engine must stop the web app and let its class loader go.
 *
 * <p>A thread counts as the engine's when its context class loader is the engine's scoped ZK
 * loader: ZK starts its threads while the engine has set that loader on the calling thread, and
 * new threads inherit it. Counting {@code Timer-*} names JVM-wide would also count other tests'
 * engines.
 */
class EngineReleaseTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
    private static final String PAGE = "/plain.zul";
    private static final int RENDERS = 5;
    /** A cancelled {@code Timer} thread exits on its own schedule, and GC needs a few rounds. */
    private static final long SETTLE_MILLIS = 10_000;
    private static final long POLL_MILLIS = 100;

    /** Pins exact releases: 9.6.0.2 (no desktop-cache timer), 10.1.0-jakarta-Eval, and the
     * 11.0.0-Beta of the issue's report (both start one timer per session). */
    static Stream<Variants.Named> variants() {
        return Variants.listenerMatrix();
    }

    /** Not the EE evaluation build: see {@link Variants#releaseMatrix}. */
    static Stream<Variants.Named> releasableVariants() {
        return Variants.releaseMatrix();
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("variants")
    void rendersLeaveNoThreadsBehind(Variants.Named variant) throws Exception {
        List<File> jars = jarsOf(variant);
        try (RenderEngine engine = RenderEngineFactory.create(jars, FIXTURES)) {
            ClassLoader loader = zkLoaderOf(engine);
            // The baseline follows one render because the EE evaluation jars start threads of their
            // own a little after startup (2 to 4 seen right after it); the claim is no growth per render.
            assertTrue(engine.renderZul(PAGE).isSuccess(), "the first render of " + PAGE + " failed");
            int afterFirstRender = threadsOf(loader).size();

            for (int i = 0; i < RENDERS; i++) {
                assertTrue(engine.renderZul(PAGE).isSuccess(), "render " + i + " of " + PAGE + " failed");
            }

            assertTrue(settlesWithin(() -> threadsOf(loader).size() <= afterFirstRender),
                    afterFirstRender + " thread(s) after the first render, but after " + RENDERS
                            + " more: " + threadsOf(loader));
        }
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("releasableVariants")
    void closingAnEngineThatRenderedReleasesItsClassLoader(Variants.Named variant) throws Exception {
        WeakReference<ClassLoader> loader = renderThenClose(jarsOf(variant), RENDERS);

        assertTrue(settlesWithin(() -> collected(loader)), "the closed engine's ZK class loader is still reachable");
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("releasableVariants")
    void closingAnEngineThatNeverRenderedReleasesItsClassLoader(Variants.Named variant) throws Exception {
        WeakReference<ClassLoader> loader = renderThenClose(jarsOf(variant), 0);

        assertTrue(settlesWithin(() -> collected(loader)), "the closed engine's ZK class loader is still reachable");
    }

    /** Builds, uses and closes an engine in its own frame, so no local variable of the caller keeps
     * the engine or its loader reachable. */
    private static WeakReference<ClassLoader> renderThenClose(List<File> jars, int renders) throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(jars, FIXTURES)) {
            for (int i = 0; i < renders; i++) {
                assertTrue(engine.renderZul(PAGE).isSuccess(), "render " + i + " of " + PAGE + " failed");
            }
            return new WeakReference<>(zkLoaderOf(engine));
        }
    }

    private static List<File> jarsOf(Variants.Named variant) {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        return res.jars;
    }

    private static List<String> threadsOf(ClassLoader loader) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getContextClassLoader() == loader)
                .map(Thread::getName)
                .sorted()
                .collect(Collectors.toList());
    }

    private static boolean collected(WeakReference<ClassLoader> loader) {
        System.gc();
        return loader.get() == null;
    }

    private static boolean settlesWithin(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + SETTLE_MILLIS;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                return false;
            }
            Thread.sleep(POLL_MILLIS);
        }
        return true;
    }

    private static ClassLoader zkLoaderOf(RenderEngine engine) throws ReflectiveOperationException {
        Field field = AbstractRenderEngine.class.getDeclaredField("zkLoader");
        field.setAccessible(true);
        return (ClassLoader) field.get(engine);
    }
}
