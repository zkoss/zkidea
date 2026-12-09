package org.zkoss.zkpreview.mockcore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.EventListener;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Package-agnostic core of the mock {@code ServletContext} (review M1, Bridge pattern): every field
 * and method whose types are servlet-API-independent lives here, so the jakarta and javax adapters
 * ({@code MockServletContext extends MockServletContextCore implements ServletContext}) share this
 * one implementation and only add the servlet-typed stubs.
 *
 * <p>Resolves resources from a real {@code webappDir} (the user's own directory containing the ZUL
 * files), except {@code /WEB-INF/zk.xml}: ZK reads that once, at bootstrap, and gets a file built
 * here instead -- the allow-listed, rendering-only settings of the project's own
 * {@code <webappDir>/WEB-INF/zk.xml}, if it has one, followed by the launcher's bundled
 * {@code /preview/zk.xml}, which registers the isolation hooks (ui-factory-class, the
 * placeholder listener). See {@link ProjectZkXmlOverlay} for what is kept and why the bundled part
 * comes last. A project file that cannot be read or parsed is ignored as a whole, and
 * {@link #configWarning()} says so.
 */
public class MockServletContextCore {

    private static final String ZK_XML_PATH = "/WEB-INF/zk.xml";
    private static final String ZK_XML_OVERLAY_RESOURCE = "/preview/zk.xml";

    private final Path webappDir;
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();
    /** The file ZK gets for {@code /WEB-INF/zk.xml}; a URL because that is what ZK asks for. */
    private final URL zkXml;
    private final Optional<String> configWarning;

    public MockServletContextCore(Path webappDir) {
        this.webappDir = webappDir;
        ProjectZkXmlOverlay.MergedZkXml merged = mergedZkXml(webappDir.resolve(ZK_XML_PATH.substring(1)));
        this.zkXml = writeTempFile(merged.xml());
        this.configWarning = merged.warning();
    }

    /** Why the project's {@code WEB-INF/zk.xml} was not (fully) applied, if it was not. */
    public Optional<String> configWarning() {
        return configWarning;
    }

    public URL getResource(String path) throws MalformedURLException {
        if (isZkXml(path)) {
            return zkXml;
        }
        File f = resourceFile(path);
        return f != null && f.exists() ? f.toURI().toURL() : null;
    }

    public InputStream getResourceAsStream(String path) {
        if (isZkXml(path)) {
            try {
                return zkXml.openStream();
            } catch (IOException e) {
                return null;
            }
        }
        File f = resourceFile(path);
        if (f == null || !f.exists()) return null;
        try {
            return new FileInputStream(f);
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    public String getRealPath(String path) {
        File f = resourceFile(path);
        return f == null ? null : f.getAbsolutePath();
    }

    public Set<String> getResourcePaths(String path) {
        return null; // ZK treats null as empty -- non-fatal
    }

    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    public Enumeration<String> getAttributeNames() {
        return Collections.enumeration(attributes.keySet());
    }

    public void setAttribute(String name, Object object) {
        // A null value means "remove" per the servlet spec, and ZK addons depend on that: zkcharts'
        // WebAppInit stores its license code -- null when there is none -- through
        // WebApp.setAttribute, which SimpleWebApp forwards here. Putting it into the backing
        // ConcurrentHashMap instead threw an NPE out of invokeWebAppInits and killed the launcher
        // before it bound a port, so any project with zkcharts on its classpath could not preview.
        if (object == null) {
            attributes.remove(name);
        } else {
            attributes.put(name, object);
        }
    }

    public void removeAttribute(String name) {
        attributes.remove(name);
    }

    public String getInitParameter(String name) {
        return null;
    }

    public Enumeration<String> getInitParameterNames() {
        return Collections.emptyEnumeration();
    }

    public boolean setInitParameter(String name, String value) {
        return false;
    }

    public String getContextPath() {
        return "";
    }

    public String getServerInfo() {
        return "ZkPreviewMockServer/1.0";
    }

    public int getMajorVersion() {
        return 5;
    }

    public int getMinorVersion() {
        return 0;
    }

    public int getEffectiveMajorVersion() {
        return 5;
    }

    public int getEffectiveMinorVersion() {
        return 0;
    }

    public String getMimeType(String file) {
        return null;
    }

    public String getServletContextName() {
        return "ZkPreviewMockContext";
    }

    public void log(String msg) {
        System.out.println("[MockCtx] " + msg);
    }

    public void log(String message, Throwable throwable) {
        System.out.println("[MockCtx] " + message);
        throwable.printStackTrace(System.out);
    }

    public void log(Exception exception, String msg) {
        System.out.println("[MockCtx] " + msg);
        exception.printStackTrace(System.out);
    }

    public Enumeration<String> getServletNames() {
        return Collections.emptyEnumeration();
    }

    public ClassLoader getClassLoader() {
        return Thread.currentThread().getContextClassLoader();
    }

    public String getVirtualServerName() {
        return "localhost";
    }

    public int getSessionTimeout() {
        return 30;
    }

    public void setSessionTimeout(int sessionTimeout) {
    }

    public String getRequestCharacterEncoding() {
        return null;
    }

    public void setRequestCharacterEncoding(String encoding) {
    }

    public String getResponseCharacterEncoding() {
        return null;
    }

    public void setResponseCharacterEncoding(String encoding) {
    }

    // Listener/role registration is a no-op in the preview mock; these signatures reference only
    // java.util.EventListener/String, so they live in the servlet-agnostic core.
    public void addListener(String className) {
    }

    public <T extends EventListener> void addListener(T t) {
    }

    public void addListener(Class<? extends EventListener> listenerClass) {
    }

    public <T extends EventListener> T createListener(Class<T> clazz) {
        return null;
    }

    public void declareRoles(String... roleNames) {
    }

    private static String bundledZkXml() {
        try (InputStream in = MockServletContextCore.class.getResourceAsStream(ZK_XML_OVERLAY_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(ZK_XML_OVERLAY_RESOURCE + " is missing from the launcher jar");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("could not read " + ZK_XML_OVERLAY_RESOURCE, e);
        }
    }

    /**
     * A project file that exists but cannot be read (permissions, not UTF-8) is ignored and reported,
     * like an unparseable one, rather than failing the whole launcher.
     */
    private static ProjectZkXmlOverlay.MergedZkXml mergedZkXml(Path projectFile) {
        String bundled = bundledZkXml();
        if (!Files.isRegularFile(projectFile)) {
            return ProjectZkXmlOverlay.merge(bundled, Optional.empty());
        }
        try {
            return ProjectZkXmlOverlay.merge(bundled, Optional.of(Files.readString(projectFile, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            return new ProjectZkXmlOverlay.MergedZkXml(bundled,
                    Optional.of("WEB-INF/zk.xml could not be read (" + e + "), so the preview ignores it"));
        }
    }

    private static URL writeTempFile(String xml) {
        try {
            Path file = Files.createTempFile("zkpreview-zk-", ".xml");
            file.toFile().deleteOnExit();
            Files.writeString(file, xml, StandardCharsets.UTF_8);
            return file.toUri().toURL();
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the preview's zk.xml to a temp file", e);
        }
    }

    private File resourceFile(String path) {
        String relative = path.startsWith("/") ? path.substring(1) : path;
        Path root = webappDir.normalize();
        Path resolved = root.resolve(relative).normalize();
        // Containment guard (mirrors PreviewHttpServer.readZulSource): a request that escapes the
        // docroot via ../ must not resolve to a file outside it. Returning null is fine -- the
        // servlet spec permits a null translation and every caller here treats null as "not found".
        if (!resolved.startsWith(root)) {
            return null;
        }
        return resolved.toFile();
    }

    private static boolean isZkXml(String path) {
        return ZK_XML_PATH.equals(path) || (path != null && path.equals(ZK_XML_PATH.substring(1)));
    }
}
