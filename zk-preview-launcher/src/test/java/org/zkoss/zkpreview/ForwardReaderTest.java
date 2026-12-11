package org.zkoss.zkpreview;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * D25: how the listing reads a component's {@code forward}s on each pinned ZK release. ZK 10 made
 * {@code AbstractComponent.getForwards()} and its {@code ForwardInfo}/{@code TargetInfo} getters
 * public, so the listing reads them there and falls back to ZK 9.6's private fields only where
 * those getters are absent. {@link ListenerListingTest}'s golden listings prove the output stays
 * the same on both paths; this test proves which path each release takes, and the D20 degrade
 * path no pinned release reaches by itself.
 *
 * <p>The hooks classes exist only inside the scoped ZK classloader, so they are reached by
 * reflection, the way {@code AbstractRenderEngine} reaches {@code ListenerCollector}.
 */
class ForwardReaderTest {

    private static final String HOOKS = "org.zkoss.zkpreview.hooks.";
    private static final String PUBLIC_GETTERS = "AbstractComponent.getForwards()";
    private static final String PRIVATE_FIELDS = "AbstractComponent._auxinf.forwards";

    static Stream<Variants.Named> versions() {
        return Variants.listenerMatrix();
    }

    @ParameterizedTest(name = "forwards are read through the API this ZK offers [{0}]")
    @MethodSource("versions")
    void readsForwardsThroughTheApiThisZkOffers(Variants.Named version) throws Exception {
        String expectedReader = version.toString().startsWith("ZK 9.") ? PRIVATE_FIELDS : PUBLIC_GETTERS;
        try (ScopedZkClassLoader zk = zkLoader(version)) {
            Class<?> readerType = zk.loadClass(HOOKS + "ZkInternals$ForwardReader");
            Object reader = hooksMethod(zk, "ZkInternals", "forwardReaderOfLoadedZk").invoke(null);
            Object button = withContextLoader(zk, () -> newButtonForwarding(zk, "onClick", "win", "onOK"));

            assertEquals(expectedReader, accessible(readerType, "description").invoke(reader));
            List<?> forwards = (List<?>) accessible(readerType, "read",
                    zk.loadClass("org.zkoss.zk.ui.AbstractComponent")).invoke(reader, button);
            assertEquals(1, forwards.size(), () -> "forwards: " + forwards);
            Object forward = forwards.get(0);
            assertEquals(List.of("onClick", "win", "onOK"), List.of(recordComponent(forward, "event"),
                    recordComponent(forward, "target"), recordComponent(forward, "targetEvent")));
        }
    }

    // A component with nothing set has no auxiliary state, on which ZK 10/11's getForwards() throws.
    @ParameterizedTest(name = "a component with nothing set has no forwards and nothing undetermined [{0}]")
    @MethodSource("versions")
    void componentWithNothingSetHasNoForwards(Variants.Named version) throws Exception {
        try (ScopedZkClassLoader zk = zkLoader(version)) {
            Object listing = newHooksObject(zk, "ListenerListing", new Class<?>[0]);
            Object internals = newHooksObject(zk, "ZkInternals", new Class<?>[] {listing.getClass()}, listing);
            Object div = withContextLoader(zk, () -> zk.loadClass("org.zkoss.zul.Div").getConstructor().newInstance());

            assertEquals(List.of(), forwardsMethod(zk, internals).invoke(internals, div));
            assertEquals(new JsonArray(), undeterminedOf(listing));
        }
    }

    // D20: a reader that fails leaves the forwards out and says so once per listing, not per component.
    @ParameterizedTest(name = "a failing forward reader degrades to one undetermined entry [{0}]")
    @MethodSource("versions")
    void failingForwardReaderDegradesToOneUndeterminedEntry(Variants.Named version) throws Exception {
        try (ScopedZkClassLoader zk = zkLoader(version)) {
            Object listing = newHooksObject(zk, "ListenerListing", new Class<?>[0]);
            Object internals = internalsWithFailingReader(zk, listing);
            Object button = withContextLoader(zk, () -> newButtonForwarding(zk, "onClick", "win", "onOK"));

            Method forwards = forwardsMethod(zk, internals);
            assertEquals(List.of(), forwards.invoke(internals, button));
            assertEquals(List.of(), forwards.invoke(internals, button));

            JsonArray undetermined = undeterminedOf(listing);
            assertEquals(1, undetermined.size(), () -> "undetermined: " + undetermined);
            JsonObject entry = undetermined.get(0).getAsJsonObject();
            assertEquals("zkInternalsUnreadable", entry.get("reason").getAsString());
            assertEquals("forward (failing reader): java.lang.NoSuchFieldException: gone",
                    entry.get("detail").getAsString());
            assertFalse(entry.has("on"), "a source left out is page-wide: " + entry);
        }
    }

    // Only an AbstractComponent holds forwards; any other Component has none, and no reader is asked.
    @ParameterizedTest(name = "a component that is no AbstractComponent has no forwards [{0}]")
    @MethodSource("versions")
    void componentOutsideAbstractComponentHasNoForwards(Variants.Named version) throws Exception {
        try (ScopedZkClassLoader zk = zkLoader(version)) {
            Object listing = newHooksObject(zk, "ListenerListing", new Class<?>[0]);
            Object internals = internalsWithFailingReader(zk, listing);
            Class<?> component = zk.loadClass("org.zkoss.zk.ui.Component");
            Object plainComponent = Proxy.newProxyInstance(zk, new Class<?>[] {component}, (proxy, method, args) -> {
                throw new UnsupportedOperationException(method.getName());
            });

            assertEquals(List.of(), forwardsMethod(zk, internals).invoke(internals, plainComponent));
            assertEquals(new JsonArray(), undeterminedOf(listing));
        }
    }

    // ------------------------------------------------------------------------------- helpers

    private static ScopedZkClassLoader zkLoader(Variants.Named version) {
        ZkClasspathResolver.Resolution res = version.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        // The parent supplies the servlet API, which ZK declares `provided`, as the launcher does in a render.
        return IsolatedRuntime.buildZkClassLoader(res.jars, ForwardReaderTest.class.getClassLoader(), null);
    }

    /** ZK looks up component definitions through the context classloader. */
    private static <T> T withContextLoader(ClassLoader loader, Callable<T> action) throws Exception {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try {
            return action.call();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private static Object newButtonForwarding(ClassLoader zk, String event, String targetPath, String targetEvent)
            throws Exception {
        Object button = zk.loadClass("org.zkoss.zul.Button").getConstructor().newInstance();
        button.getClass().getMethod("addForward", String.class, String.class, String.class)
                .invoke(button, event, targetPath, targetEvent);
        return button;
    }

    private static Object internalsWithFailingReader(ClassLoader zk, Object listing) throws Exception {
        Class<?> readerType = zk.loadClass(HOOKS + "ZkInternals$ForwardReader");
        return newHooksObject(zk, "ZkInternals", new Class<?>[] {listing.getClass(), readerType},
                listing, failingReader(readerType));
    }

    private static Method forwardsMethod(ClassLoader zk, Object internals) throws Exception {
        return accessible(internals.getClass(), "forwards", zk.loadClass("org.zkoss.zk.ui.Component"));
    }

    private static Object failingReader(Class<?> readerType) {
        return Proxy.newProxyInstance(readerType.getClassLoader(), new Class<?>[] {readerType},
                (proxy, method, args) -> {
                    if (method.getName().equals("description")) {
                        return "failing reader";
                    }
                    throw new NoSuchFieldException("gone");
                });
    }

    private static JsonArray undeterminedOf(Object listing) throws Exception {
        String json = (String) accessible(listing.getClass(), "toJson", String.class).invoke(listing, (Object) null);
        return JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonArray("undetermined");
    }

    private static Method hooksMethod(ClassLoader zk, String className, String methodName) throws Exception {
        return accessible(zk.loadClass(HOOKS + className), methodName);
    }

    private static Object newHooksObject(ClassLoader zk, String className, Class<?>[] parameterTypes,
            Object... args) throws Exception {
        Constructor<?> constructor = zk.loadClass(HOOKS + className).getDeclaredConstructor(parameterTypes);
        constructor.setAccessible(true);
        return constructor.newInstance(args);
    }

    private static Object recordComponent(Object record, String name) throws Exception {
        return accessible(record.getClass(), name).invoke(record);
    }

    /** The hooks types are package-private and live in another classloader's package. */
    private static Method accessible(Class<?> type, String name, Class<?>... parameterTypes) throws Exception {
        Method method = type.getDeclaredMethod(name, parameterTypes);
        method.setAccessible(true);
        return method;
    }
}
