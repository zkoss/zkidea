package org.zkoss.zkpreview;

import org.zkoss.zkpreview.mockcore.ClasspathZkXml;

import javax.management.JMException;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Child-first (for {@code org.zkoss.*}) classloader used to load a specific,
 * caller-supplied ZK version plus the injected isolation-hook classes.
 *
 * <p>Child-first for {@code org.zkoss.*} lets the resolved ZK jars win over any
 * ZK classes that might otherwise be visible through the parent chain (mirrors
 * the existing spike's {@code ZkMockRenderer} loader).
 *
 * <p>If a {@link ForbiddenLoadTracker} is supplied, any class name matching one
 * of its forbidden prefixes is recorded and rejected outright -- used by the
 * AC-4 isolation tests as defense-in-depth on top of "the class is genuinely
 * unreachable from this loader's classpath".
 *
 * <p><b>Thread safety (review R2-CRIT1).</b> One instance is shared by every request
 * thread of a preview server, and ZK loads component/util classes lazily on those
 * threads, so the child-first branch below must hold {@code getClassLoadingLock(name)}
 * exactly like the JDK's own {@code ClassLoader.loadClass} does -- otherwise two
 * threads both first to touch a class both reach {@code defineClass} and the loser
 * gets {@code LinkageError: attempted duplicate class definition}. Registering as
 * parallel-capable keeps that lock per class name rather than per loader, so the
 * burst of concurrent {@code /zkau/web/*} fetches a single page produces still loads
 * distinct classes in parallel.
 *
 * <p><b>Classpath configuration files (#116, #118, #143).</b> ZK reads every
 * {@code metainfo/zk/zk.xml}, {@code config.xml}, {@code lang-addon.xml} and {@code lang.xml}
 * through this loader (the thread context loader during bootstrap). One from a project directory --
 * a compiled output or resource root -- would otherwise reach ZK unfiltered and run the classes it
 * names, so ZK gets its filtered copy ({@link ClasspathZkXml}) instead. Two kinds of file are not handed out from a project
 * directory at all: the configuration files of logback, log4j2 and log4j 1.x, whose appenders and
 * other named classes the logging library loads when ZK first logs, and {@code META-INF/services}
 * files, whose providers a {@code ServiceLoader} creates (the JDK's own XML factory lookup, which
 * ZK's parser makes while it starts, included). A jar's copy of any of these files passes unchanged.
 */
public final class ScopedZkClassLoader extends URLClassLoader {

    static {
        registerAsParallelCapable();
    }

    /** Classpath resource name -> how a project directory's copy of it is filtered for ZK. */
    private static final Map<String, Function<URL, Optional<URL>>> PROJECT_FILE_FILTERS = Map.of(
            "metainfo/zk/zk.xml", ClasspathZkXml::filteredCopy,
            "metainfo/zk/config.xml", ClasspathZkXml::filteredCopy,
            "metainfo/zk/lang-addon.xml", ClasspathZkXml::filteredLangAddonCopy,
            "metainfo/zk/lang.xml", ClasspathZkXml::filteredLangCopy);

    /**
     * The files logback 1.2 to 1.5 configures itself from: {@code logback.groovy} in early 1.2
     * releases (1.2.3, 1.2.4; not 1.2.11, 1.2.12), the {@code .scmo} ones in later 1.4 releases
     * (1.4.11, 1.4.14, 1.5.21; not 1.3.0, 1.4.7), read from the jars' class files. Without them
     * logback uses its default console configuration.
     */
    private static final Set<String> LOGBACK_CONFIGURATION_FILES = Set.of(
            "logback-test.scmo", "logback.scmo", "logback-test.xml", "logback.groovy", "logback.xml");

    /**
     * The log4j files, other than log4j2's configuration files, that name classes log4j loads: log4j2's
     * provider file and plugin cache, and log4j 1.x's configuration files. Checked on log4j 2.19.0
     * and 1.2.17 only.
     */
    private static final Set<String> LOG4J_FILES = Set.of(
            "META-INF/log4j-provider.properties",
            "META-INF/org/apache/logging/log4j/core/config/plugins/Log4j2Plugins.dat",
            "log4j.xml", "log4j.properties");

    private static final String LOG4J2_FILE_PREFIX = "log4j2";

    private static final List<String> LOG4J2_FILE_EXTENSIONS =
            List.of(".properties", ".yaml", ".yml", ".json", ".jsn", ".xml");

    private static final String SERVICES_PREFIX = "META-INF/services/";

    private static final Function<URL, Optional<URL>> HIDDEN = projectFile -> Optional.empty();

    private static final String DIRECTORY_PROTOCOL = "file";

    private final ForbiddenLoadTracker forbiddenLoadTracker;

    /** By {@code URL} string, since {@code URL.equals} may resolve host names; empty means dropped. */
    private final Map<String, Optional<URL>> previewCopies = new ConcurrentHashMap<>();

    public ScopedZkClassLoader(URL[] urls, ClassLoader parent, ForbiddenLoadTracker forbiddenLoadTracker) {
        super("zk-preview-scoped", urls, parent);
        this.forbiddenLoadTracker = forbiddenLoadTracker;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (forbiddenLoadTracker != null && forbiddenLoadTracker.isForbidden(name)) {
            forbiddenLoadTracker.recordAttempt(name);
            throw new ClassNotFoundException(name + " is on the forbidden-load list (isolation test)");
        }
        if (name.startsWith("org.zkoss.")) {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    try {
                        c = findClass(name);
                    } catch (ClassNotFoundException ignored) {
                        // Fall through to standard parent-first delegation below.
                    }
                }
                if (c != null) {
                    if (resolve) resolveClass(c);
                    return c;
                }
            }
        }
        return super.loadClass(name, resolve);
    }

    @Override
    public Enumeration<URL> findResources(String name) throws IOException {
        Enumeration<URL> found = super.findResources(name);
        Optional<Function<URL, Optional<URL>>> filter = projectFileFilter(name);
        if (filter.isEmpty()) {
            return found;
        }
        return Collections.enumeration(previewCopies(found, filter.get()));
    }

    /**
     * The first of {@link #findResources}, so a jar's copy passes even behind a hidden directory copy.
     * Null when the lookup fails, as {@code ClassLoader.getResource} promises its callers (logback,
     * {@code ServiceLoader}).
     */
    @Override
    public URL findResource(String name) {
        Optional<Function<URL, Optional<URL>>> filter = projectFileFilter(name);
        if (filter.isEmpty()) {
            return super.findResource(name);
        }
        try {
            return previewCopies(super.findResources(name), filter.get()).stream().findFirst().orElse(null);
        } catch (IOException e) {
            System.err.println("[zk-preview] could not look up the classpath resource " + name + ": " + e);
            return null;
        }
    }

    /** How a project directory's copy of {@code name} is handed out, if it is not handed out as is. */
    private static Optional<Function<URL, Optional<URL>>> projectFileFilter(String name) {
        if (name.startsWith(SERVICES_PREFIX) || LOGBACK_CONFIGURATION_FILES.contains(name)
                || LOG4J_FILES.contains(name) || isLog4j2File(name)) {
            return Optional.of(HIDDEN);
        }
        return Optional.ofNullable(PROJECT_FILE_FILTERS.get(name));
    }

    /**
     * Whether log4j2 may configure itself from {@code name}: a root-level {@code log4j2*} file of a
     * configuration format. By prefix, since log4j2 also looks up names with a class loader's hash
     * after {@code log4j2} or {@code log4j2-test}, and its {@code log4j2.component.properties} and
     * {@code log4j2.system.properties} can name the classes it loads. Checked on log4j 2.19.0 only.
     */
    private static boolean isLog4j2File(String name) {
        return name.startsWith(LOG4J2_FILE_PREFIX) && name.indexOf('/') < 0
                && LOG4J2_FILE_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    private List<URL> previewCopies(Enumeration<URL> found, Function<URL, Optional<URL>> filter) {
        List<URL> copies = new ArrayList<>();
        for (URL url : Collections.list(found)) {
            previewCopy(url, filter).ifPresent(copies::add);
        }
        return copies;
    }

    /**
     * What the preview JVM reads for one such file. A jar's passes unchanged: ZK's own jars set
     * their theme provider, factories and components there. A project directory's is filtered or
     * hidden, once per file.
     */
    private Optional<URL> previewCopy(URL url, Function<URL, Optional<URL>> filter) {
        if (!DIRECTORY_PROTOCOL.equals(url.getProtocol())) {
            return Optional.of(url);
        }
        return previewCopies.computeIfAbsent(url.toExternalForm(), key -> filter.apply(url));
    }

    /**
     * Also unregisters the MBeans whose classes this loader defined. The MBean server is JVM-wide, so
     * one left behind keeps the closed loader reachable for the life of the process (#142). A library
     * on the render classpath may register some and unregister them only on a shutdown nothing here
     * signals: log4j-core, on {@code manual-test}'s classpath, registers its {@code LoggerContextAdmin}.
     */
    @Override
    public void close() throws IOException {
        unregisterOwnMBeans();
        super.close();
    }

    private void unregisterOwnMBeans() {
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        for (ObjectName name : server.queryNames(null, null)) {
            try {
                if (server.getClassLoaderFor(name) == this) {
                    server.unregisterMBean(name);
                }
            } catch (JMException e) {
                System.err.println("[zk-preview] failed to unregister MBean " + name + ": " + e);
            }
        }
    }
}
