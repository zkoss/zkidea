package org.zkoss.zkpreview.testutil;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Resolves a real ZK classpath for tests, via {@code mvn dependency:build-classpath}.
 * Never throws: {@link Resolution#jars} is null (with {@link Resolution#skipReason}
 * populated) when resolution isn't possible in this environment, so tests can skip
 * cleanly instead of false-failing on machines without network/Maven access.
 */
public final class ZkClasspathResolver {

    public static final class Resolution {
        public final List<File> jars;
        public final String skipReason;

        private Resolution(List<File> jars, String skipReason) {
            this.jars = jars;
            this.skipReason = skipReason;
        }
    }

    private ZkClasspathResolver() {
    }

    /**
     * The non-evaluation build of the ZK EE release manual-test/pom.xml pins (10.1.0-jakarta-Eval). The
     * evaluation jars start a licence-quota {@code Timer} and a shutdown hook per engine that nothing
     * stops, so a closed evaluation engine keeps its class loader reachable: on it, a late full GC
     * on the default 512m test heap still left 432m live (#142). Resolving this build needs the ZK EE
     * repository's credentials; without them, tests on it skip.
     */
    public static final String JAKARTA_ZK_VERSION = "10.1.0-jakarta";

    private static volatile Resolution cachedJavax;
    private static volatile Resolution cachedLogback;
    private static volatile Resolution cachedLog4j1;
    private static final java.util.Map<String, Resolution> cachedManualTestVersions = new java.util.HashMap<>();

    /** Jakarta variant: manual-test/pom.xml on {@link #JAKARTA_ZK_VERSION}. Memoized per JVM. */
    public static Resolution resolveJakarta() {
        return resolveManualTest(JAKARTA_ZK_VERSION);
    }

    /**
     * The jakarta variant's dependencies with logback-classic 1.4.14 in place of log4j2, from the
     * fixture pom {@code src/test/resources/poms/logback-classpath.xml} (#143). Memoized per JVM.
     */
    public static synchronized Resolution resolveLogback() {
        if (cachedLogback != null) return cachedLogback;
        File pom = new File(repoRoot(), "zk-preview-launcher/src/test/resources/poms/logback-classpath.xml");
        if (!pom.isFile()) {
            return cachedLogback = skip("logback-classpath.xml not found at " + pom.getAbsolutePath());
        }
        return cachedLogback = runMvnBuildClasspath(pom, false);
    }

    /**
     * The jakarta variant's dependencies with log4j 1.2.17 (through slf4j-log4j12 1.7.25) in place
     * of log4j2, from the fixture pom {@code src/test/resources/poms/log4j1-classpath.xml} (#143).
     * Memoized per JVM.
     */
    public static synchronized Resolution resolveLog4j1() {
        if (cachedLog4j1 != null) return cachedLog4j1;
        File pom = new File(repoRoot(), "zk-preview-launcher/src/test/resources/poms/log4j1-classpath.xml");
        if (!pom.isFile()) {
            return cachedLog4j1 = skip("log4j1-classpath.xml not found at " + pom.getAbsolutePath());
        }
        return cachedLog4j1 = runMvnBuildClasspath(pom, false);
    }

    /**
     * The in-repo manual-test/pom.xml with its {@code zk.version} property overridden, for tests
     * that must run on one exact ZK release ({@link #resolveJavax()} picks whatever 9.x the machine
     * has). Memoized per version and JVM.
     */
    public static synchronized Resolution resolveManualTest(String zkVersion) {
        Resolution cached = cachedManualTestVersions.get(zkVersion);
        if (cached != null) return cached;
        File pom = new File(repoRoot(), "manual-test/pom.xml");
        Resolution r = pom.isFile()
                ? runMvnBuildClasspath(pom, List.of("-Dzk.version=" + zkVersion))
                : skip("manual-test/pom.xml not found at " + pom.getAbsolutePath());
        cachedManualTestVersions.put(zkVersion, r);
        return r;
    }

    /**
     * Javax variant: prefers the real ZK 9.x javax.servlet project at
     * {@code ~/Documents/workspace/SUPPORT/zk9support} (its jars are typically already
     * cached locally, so this needs no network) and falls back to a throwaway pom hitting
     * ZK's free CE Maven repo (ZK CE 9.6.0.2) when that project isn't present, e.g. on a
     * clean checkout of this repo alone. Memoized per JVM.
     */
    public static synchronized Resolution resolveJavax() {
        if (cachedJavax != null) return cachedJavax;

        File zk9supportPom = new File(System.getProperty("user.home"),
                "Documents/workspace/SUPPORT/zk9support/pom.xml");
        if (zk9supportPom.isFile()) {
            Resolution r = runMvnBuildClasspath(zk9supportPom, false);
            if (r.jars != null) return cachedJavax = r;
        }

        try {
            Path pom = Files.createTempFile("zkpreview-javax-probe-", ".xml");
            Files.writeString(pom, JAVAX_PROBE_POM, StandardCharsets.UTF_8);
            Resolution r = runMvnBuildClasspath(pom.toFile(), true);
            Files.deleteIfExists(pom);
            return cachedJavax = r;
        } catch (IOException e) {
            return cachedJavax = skip("Could not write throwaway probe pom: " + e);
        }
    }

    /**
     * Resolves an arbitrary caller-supplied pom. Used by {@link AddonMatrix}, whose rows each
     * pin their own ZK core alongside an add-on, so neither {@link #resolveJakarta()} nor
     * {@link #resolveJavax()} (both hard-wired to one ZK version) can serve them. Not
     * memoized -- the caller owns caching.
     */
    public static Resolution resolve(String pomXml) {
        try {
            Path pom = Files.createTempFile("zkpreview-resolve-", ".xml");
            Files.writeString(pom, pomXml, StandardCharsets.UTF_8);
            Resolution r = runMvnBuildClasspath(pom.toFile(), true);
            Files.deleteIfExists(pom);
            return r;
        } catch (IOException e) {
            return skip("Could not write pom: " + e);
        }
    }

    private static Resolution runMvnBuildClasspath(File pom, boolean online) {
        return runMvnBuildClasspath(pom, List.of());
    }

    private static Resolution runMvnBuildClasspath(File pom, List<String> extraArgs) {
        File mvn = findMvn();
        if (mvn == null) {
            return skip("mvn executable not found on PATH");
        }
        try {
            Path cpFile = Files.createTempFile("zkpreview-cp-", ".txt");
            List<String> cmd = new ArrayList<>(List.of(
                    mvn.getAbsolutePath(), "-f", pom.getAbsolutePath(),
                    "dependency:build-classpath",
                    "-Dmdep.outputFile=" + cpFile.toAbsolutePath(), "-q"));
            cmd.addAll(extraArgs);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) out.append(line).append('\n');
            }
            boolean done = p.waitFor(180, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return skip("mvn dependency:build-classpath timed out");
            }
            if (p.exitValue() != 0) {
                Files.deleteIfExists(cpFile);
                return skip("mvn dependency:build-classpath exited " + p.exitValue() + ":\n" + out);
            }
            String cp = Files.readString(cpFile, StandardCharsets.UTF_8).trim();
            Files.deleteIfExists(cpFile);
            if (cp.isBlank()) {
                return skip("mvn dependency:build-classpath produced an empty classpath");
            }
            List<File> jars = new ArrayList<>();
            for (String entry : cp.split(File.pathSeparator)) {
                if (!entry.isBlank()) jars.add(new File(entry.trim()));
            }
            return new Resolution(jars, null);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return skip("mvn invocation failed: " + e);
        }
    }

    private static File findMvn() {
        String[] candidates = {"/Applications/maven-3.9.1/bin/mvn", "/usr/local/bin/mvn", "/usr/bin/mvn"};
        for (String c : candidates) {
            File f = new File(c);
            if (f.isFile()) return f;
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                File f = new File(dir, "mvn");
                if (f.isFile()) return f;
            }
        }
        return null;
    }

    private static Resolution skip(String reason) {
        return new Resolution(null, reason);
    }

    private static File repoRoot() {
        String prop = System.getProperty("zkpreview.repoRoot");
        if (prop != null) return new File(prop);
        // Fallback when not run through Gradle: walk up from the working directory.
        File dir = new File("").getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) return dir;
            dir = dir.getParentFile();
        }
        return new File(".");
    }

    private static final String JAVAX_PROBE_POM =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n" +
            "  <modelVersion>4.0.0</modelVersion>\n" +
            "  <groupId>org.zkoss.zkpreview</groupId>\n" +
            "  <artifactId>javax-zk-probe</artifactId>\n" +
            "  <version>1.0-SNAPSHOT</version>\n" +
            "  <packaging>pom</packaging>\n" +
            "  <dependencies>\n" +
            "    <dependency>\n" +
            "      <groupId>org.zkoss.zk</groupId>\n" +
            "      <artifactId>zkbind</artifactId>\n" +
            "      <version>9.6.0.2</version>\n" +
            "    </dependency>\n" +
            "    <dependency>\n" +
            "      <groupId>javax.servlet</groupId>\n" +
            "      <artifactId>javax.servlet-api</artifactId>\n" +
            "      <version>4.0.1</version>\n" +
            "      <scope>provided</scope>\n" +
            "    </dependency>\n" +
            "  </dependencies>\n" +
            "  <repositories>\n" +
            "    <repository>\n" +
            "      <id>ZK CE</id>\n" +
            "      <name>ZK CE Repository</name>\n" +
            "      <url>https://mavensync.zkoss.org/maven2</url>\n" +
            "    </repository>\n" +
            "  </repositories>\n" +
            "</project>\n";
}
