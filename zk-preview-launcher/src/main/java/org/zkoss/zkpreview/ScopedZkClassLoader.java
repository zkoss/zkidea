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
 * <p><b>Classpath configuration files (#116, #118).</b> ZK reads every {@code metainfo/zk/zk.xml},
 * {@code config.xml} and {@code lang-addon.xml} through this loader (the thread context loader during
 * bootstrap). One from a project directory -- a compiled output or resource root -- would otherwise
 * reach ZK unfiltered and run the classes it names, so ZK gets its filtered copy
 * ({@link ClasspathZkXml}) instead. {@code metainfo/zk/lang.xml} is not filtered.
 */
public final class ScopedZkClassLoader extends URLClassLoader {

    static {
        registerAsParallelCapable();
    }

    /** Classpath resource name -> how a project directory's copy of it is filtered for ZK. */
    private static final Map<String, Function<URL, Optional<URL>>> PROJECT_FILE_FILTERS = Map.of(
            "metainfo/zk/zk.xml", ClasspathZkXml::filteredCopy,
            "metainfo/zk/config.xml", ClasspathZkXml::filteredCopy,
            "metainfo/zk/lang-addon.xml", ClasspathZkXml::filteredLangAddonCopy);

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
        Function<URL, Optional<URL>> filter = PROJECT_FILE_FILTERS.get(name);
        if (filter == null) {
            return found;
        }
        List<URL> forZk = new ArrayList<>();
        for (URL url : Collections.list(found)) {
            previewCopy(url, filter).ifPresent(forZk::add);
        }
        return Collections.enumeration(forZk);
    }

    @Override
    public URL findResource(String name) {
        URL url = super.findResource(name);
        Function<URL, Optional<URL>> filter = PROJECT_FILE_FILTERS.get(name);
        if (url == null || filter == null) {
            return url;
        }
        return previewCopy(url, filter).orElse(null);
    }

    /**
     * What ZK reads for one classpath configuration file. A jar's passes unchanged: ZK's own jars
     * set their theme provider, factories and components there. A project directory's is filtered,
     * once per file.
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
