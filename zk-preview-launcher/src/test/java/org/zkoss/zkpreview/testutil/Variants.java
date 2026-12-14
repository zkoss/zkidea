package org.zkoss.zkpreview.testutil;

import java.util.stream.Stream;

/** Shared {@code @MethodSource} for parametrizing tests over both servlet-API variants. */
public final class Variants {

    private Variants() {
    }

    public static Stream<Named> both() {
        return Stream.of(
                new Named("jakarta (ZK 10.1.0-jakarta)", ZkClasspathResolver::resolveJakarta),
                new Named("javax (ZK CE 9.6.0.2)", ZkClasspathResolver::resolveJavax));
    }

    /** The three releases ?listeners=json is pinned to: the oldest supported javax, a jakarta, and ZK 11 (javax). */
    public static Stream<Named> listenerMatrix() {
        return Stream.of(
                new Named("ZK 9.6.0.2 javax", () -> ZkClasspathResolver.resolveManualTest("9.6.0.2")),
                new Named("ZK 10.1.0-jakarta-Eval", () -> ZkClasspathResolver.resolveManualTest("10.1.0-jakarta-Eval")),
                new Named("ZK 11.0.0-Beta javax", () -> ZkClasspathResolver.resolveManualTest("11.0.0-Beta")));
    }

    /**
     * Releases whose closed render engine can let go of its class loader (#142): the oldest supported
     * javax, a jakarta release that predates ZK-6102 (so its session timers stop only when the session
     * ends), and ZK 11. The jakarta one is not the evaluation build {@link #listenerMatrix} pins: the EE
     * evaluation jars start a licence-quota {@code Timer} and a shutdown hook that no web-app shutdown
     * stops, so an evaluation engine's loader stays reachable however it is closed.
     */
    public static Stream<Named> releaseMatrix() {
        return Stream.of(
                new Named("ZK 9.6.0.2 javax", () -> ZkClasspathResolver.resolveManualTest("9.6.0.2")),
                new Named("ZK 10.1.0-jakarta", () -> ZkClasspathResolver.resolveManualTest("10.1.0-jakarta")),
                new Named("ZK 11.0.0-Beta javax", () -> ZkClasspathResolver.resolveManualTest("11.0.0-Beta")));
    }

    public static final class Named {
        private final String label;
        private final java.util.function.Supplier<ZkClasspathResolver.Resolution> resolver;

        Named(String label, java.util.function.Supplier<ZkClasspathResolver.Resolution> resolver) {
            this.label = label;
            this.resolver = resolver;
        }

        public ZkClasspathResolver.Resolution resolve() {
            return resolver.get();
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
