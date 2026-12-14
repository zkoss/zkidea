package org.zkoss.zkpreview.testutil;

import java.util.stream.Stream;

/** Shared {@code @MethodSource} for parametrizing tests over both servlet-API variants. */
public final class Variants {

    private Variants() {
    }

    public static Stream<Named> both() {
        return Stream.of(
                new Named("jakarta (ZK EE " + ZkClasspathResolver.JAKARTA_ZK_VERSION + ")",
                        ZkClasspathResolver::resolveJakarta),
                new Named("javax (zk9support's ZK 9.x, else ZK CE 9.6.0.2)", ZkClasspathResolver::resolveJavax));
    }

    /**
     * Exact releases, for tests whose claim depends on the ZK version: the oldest supported javax, a
     * jakarta release that predates ZK-6102 (so its session timers stop only when the session ends),
     * and ZK 11. The jakarta one is the non-evaluation build: see
     * {@link ZkClasspathResolver#JAKARTA_ZK_VERSION}.
     */
    public static Stream<Named> pinnedReleases() {
        return Stream.of(
                new Named("ZK 9.6.0.2 javax", () -> ZkClasspathResolver.resolveManualTest("9.6.0.2")),
                new Named("ZK " + ZkClasspathResolver.JAKARTA_ZK_VERSION, ZkClasspathResolver::resolveJakarta),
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
