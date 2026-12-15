package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.jakarta.JakartaRenderEngine;
import org.zkoss.zkpreview.javax.JavaxRenderEngine;
import org.zkoss.zkpreview.mockcore.MockServletContextCore;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * #81: the preview applies the rendering-relevant part of the project's own
 * {@code <docroot>/WEB-INF/zk.xml} and nothing else. Every docroot here is a fresh temp directory
 * with a real {@code WEB-INF/zk.xml}, read through the production path (the mock servlet context).
 * The T9 control and the T11 cases also add a classpath {@code metainfo/zk/zk.xml} or a stand-in
 * context, each said so where it is used; T12 (#116) covers the project's own classpath
 * {@code metainfo/zk/zk.xml}, which gets the same filter, T13 (#118) its
 * {@code metainfo/zk/config.xml} (the same filter) and {@code lang-addon.xml} (its own allow-list),
 * and T14 (#143) its {@code lang.xml}, logback, log4j2 and log4j 1.x configuration and
 * {@code META-INF/services} files.
 *
 * <p>Each isolation test whose project settings can apply also puts an allowed, measured marker
 * ({@code <embed>}) in the same file, so it proves the file was read; a project file the launcher
 * ignored entirely would pass the isolation half trivially.
 */
class ProjectZkXmlTest {

    private static final List<String> CANARY_PREFIX = List.of("org.zkoss.zkpreview.testcanary.");

    /** Same page as {@code fixtures/viewmodel-bind.zul}: with the hooks lost, ZK would load the VM. */
    private static final String VIEWMODEL_PAGE = "<zk>\n"
            + "    <window viewModel=\"@id('vm') @init('org.zkoss.zkpreview.testcanary.CanaryViewModel')\">\n"
            + "        <label value=\"@load(vm.greeting)\"/>\n"
            + "    </window>\n"
            + "</zk>\n";

    /** Rendered by {@code PlaceholderInjector}; absent if the bundled listener was lost. */
    private static final String PLACEHOLDER = "vm.greeting";

    private static final String NOTICE_ID = "zkpreviewConfigWarning";

    private static final String WEB_INF_ZK_XML = "/WEB-INF/zk.xml";

    private static final String CONFIG_PATH_PROPERTY = "org.zkoss.zk.config.path";

    private static final String CLASSPATH_ZK_XML = "metainfo/zk/zk.xml";

    private static final String CLASSPATH_CONFIG_XML = "metainfo/zk/config.xml";

    private static final String CLASSPATH_LANG_ADDON = "metainfo/zk/lang-addon.xml";

    /** Uses {@code <probebox>}, which only the probe lang-addon defines; see {@link #probeboxDefinition}. */
    private static final String PROBEBOX_PAGE = "<zk><probebox/></zk>\n";

    /** Plain, not a ZK component: the tracker refuses it before ZK could check. */
    private static final String CANARY_COMPONENT_CLASS = "org.zkoss.zkpreview.testcanary.CanaryComposer";

    /** The sclass the probebox definition sets, so it renders only if the definition applied. */
    private static final String PROBEBOX_MARK = "PROBEBOXDEFINITIONMARK";

    /** How a groupbox renders with {@code org.zkoss.zul.Groupbox.mold=3d}; measured for T10's {@code mold} case. */
    private static final String GROUPBOX_3D_MARK = ",'3d']";

    /** The system property a lang-addon {@code <zscript>} appends to each time it runs. */
    private static final String ZSCRIPT_PROBE_KEY = "zkpreview.probe.langAddonZscriptRuns";

    private static final String ZSCRIPT_PROBE = "<zscript>System.setProperty(\"" + ZSCRIPT_PROBE_KEY
            + "\", System.getProperty(\"" + ZSCRIPT_PROBE_KEY + "\", \"\") + \"x\");</zscript>";

    /** EL and a binding, but no zscript: neither creates a zscript interpreter. */
    private static final String NO_ZSCRIPT_PAGE = "<zk>\n"
            + "    <window viewModel=\"@id('vm') @init('org.zkoss.zkpreview.testcanary.CanaryViewModel')\">\n"
            + "        <label value=\"@load(vm.greeting)\"/>\n"
            + "        <label value=\"${1 + 1}\"/>\n"
            + "    </window>\n"
            + "</zk>\n";

    private static final String PAGE_ZSCRIPT_MARK = "PAGEZSCRIPTMARK";

    private static final String ZSCRIPT_PAGE = "<zk><zscript>String mark = \"" + PAGE_ZSCRIPT_MARK + "\";</zscript>"
            + "<label value=\"${mark}\"/></zk>\n";

    private static final String CLASSPATH_LANG_XML = "metainfo/zk/lang.xml";

    private static final String PROBE_LANGUAGE = "zkpreviewprobe/html";

    private static final String PROBE_LANGUAGE_NAMESPACE = "http://zkpreview.example/probe";

    /** Uses {@code <probebox>} from the probe language, which only a project {@code lang.xml} defines. */
    private static final String PROBE_LANGUAGE_PAGE =
            "<zk xmlns:p=\"" + PROBE_LANGUAGE_NAMESPACE + "\"><p:probebox/></zk>\n";

    /** The label the probe language's macro component's page sets. */
    private static final String PROBE_MACRO_MARK = "PROBEMACROMARK";

    /** Text in a page of the probe language, which only its label template turns into a label. */
    private static final String PROBE_LABEL_MARK = "PROBELABELMARK";

    /** The title of a native element in a page of the probe language. */
    private static final String PROBE_NATIVE_MARK = "PROBENATIVEMARK";

    /** Reaches the zul.lang.wpd the page links, whatever the version path. */
    private static final Pattern ZUL_LANG_WPD_URL = Pattern.compile("/zkau/web/[^\"']*/js/zul\\.lang\\.wpd");

    /** A key from {@code msgzul}, which ZK's {@code ZulMessageLoader} adds to zul.lang.wpd. */
    private static final String ZUL_MESSAGE_KEY = "DATE_REQUIRED";

    /** The system property a project {@code lang.xml} would set. */
    private static final String LANG_XML_PROPERTY_KEY = "zkpreview.probe.langXmlSystemProperty";

    static Stream<Variants.Named> variants() {
        return Variants.both();
    }

    // ---- T1 / T2: the allowed settings reach the page -----------------------------------------

    @ParameterizedTest(name = "T1 theme-uri links the project stylesheet, which is served [{0}]")
    @MethodSource("variants")
    void themeUriLinksTheProjectStylesheet(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk><desktop-config><theme-uri>/css/custom.css</theme-uri></desktop-config></zk>");
        write(docroot.resolve("css/custom.css"), ".THEMEURIMARKER{color:red}");
        write(docroot.resolve("page.zul"), "<zk><button label=\"Hi\"/></zk>");

        try (Served served = Served.start(res, docroot)) {
            HttpResponse<String> page = served.get("/page.zul");
            assertEquals(200, page.statusCode(), page::body);
            assertTrue(page.body().contains("href=\"/css/custom.css\""),
                    () -> "the theme-uri stylesheet must be linked: " + page.body());

            HttpResponse<String> css = served.get("/css/custom.css");
            assertEquals(200, css.statusCode());
            assertTrue(css.body().contains("THEMEURIMARKER"), css::body);
        }
    }

    @ParameterizedTest(name = "T2 embed content lands in the page head [{0}]")
    @MethodSource("variants")
    void embedContentLandsInThePage(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk>" + embed("<style>.EMBEDSTYLEMARK{color:red}</style>"
                + "<script>var EMBEDSCRIPTMARK=1;</script>") + "</zk>");
        write(docroot.resolve("page.zul"), "<zk><button label=\"Hi\"/></zk>");

        String html = renderOk(res, docroot, "/page.zul", null);

        assertTrue(html.contains("EMBEDSTYLEMARK"), html);
        assertTrue(html.contains("EMBEDSCRIPTMARK"), html);
    }

    // ---- T4 / T5 / T9: isolation survives whatever the project declares ------------------------

    @ParameterizedTest(name = "T4 project system-config and listener cannot replace the hooks [{0}]")
    @MethodSource("variants")
    void projectHooksCannotReplaceTheIsolationHooks(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk>"
                + "<system-config>"
                + "<ui-factory-class>org.zkoss.zkpreview.testcanary.ProjectUiFactory</ui-factory-class>"
                + "<disable-event-thread>false</disable-event-thread>"
                + "</system-config>"
                + "<listener><listener-class>org.zkoss.zkpreview.testcanary.ProjectListener</listener-class></listener>"
                + embed("<script>var ISOLATIONREADMARK=1;</script>")
                + "</zk>");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        String html = renderOk(res, docroot, "/page.zul", tracker);

        assertTrue(html.contains("ISOLATIONREADMARK"), () -> "the project zk.xml was not read: " + html);
        assertTrue(html.contains(PLACEHOLDER), () -> "the bundled PlaceholderInjector must still run: " + html);
        assertTrue(tracker.getAttempts().isEmpty(),
                "no project class may be loaded, but these were: " + tracker.getAttempts());
    }

    @ParameterizedTest(name = "T5 an unparseable zk.xml keeps isolation and shows a warning [{0}]")
    @MethodSource("variants")
    void unparseableZkXmlKeepsIsolationAndWarns(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk>"
                + "<listener><listener-class>org.zkoss.zkpreview.testcanary.ProjectListener</listener-class></listener>"
                + "<desktop-config><theme-uri>/css/custom.css</theme-uri>"
                + "</zk>");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (Served served = Served.start(res, docroot, tracker)) {
            assertTrue(served.engine.configWarning().isPresent(), "a broken zk.xml must produce a warning");
            HttpResponse<String> page = served.get("/page.zul");
            assertEquals(200, page.statusCode(), page::body);
            assertTrue(page.body().contains(NOTICE_ID), () -> "the served page must show the notice: " + page.body());
            assertTrue(page.body().contains(PLACEHOLDER), page::body);
        }
        assertTrue(tracker.getAttempts().isEmpty(), "no project class may be loaded: " + tracker.getAttempts());
    }

    @ParameterizedTest(name = "T5 the notice also shows on the error page of a broken .zul [{0}]")
    @MethodSource("variants")
    void unparseableZkXmlIsNamedOnTheErrorPageToo(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk><desktop-config>");
        write(docroot.resolve("page.zul"), "<zk><button></zk>");

        try (Served served = Served.start(res, docroot)) {
            HttpResponse<String> page = served.get("/page.zul");
            assertEquals(500, page.statusCode(), page::body);
            assertTrue(page.body().contains(NOTICE_ID), () -> "the error page must show the notice: " + page.body());
        }
    }

    @ParameterizedTest(name = "T5b settings ZK would reject are dropped, so later settings still apply [{0}]")
    @MethodSource("variants")
    void rejectedShapesAreDroppedSoLaterSettingsStillApply(Variants.Named variant, @TempDir Path docroot)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk>"
                + embed("<script>var SHAPEREADMARK=1;</script>")
                + "<library-property><name>org.zkoss.theme.preferred</name></library-property>"
                + "<device-config><embed>no device type</embed></device-config>"
                + "<client-config><data-handler><script>var x;</script></data-handler></client-config>"
                // ZK reads the first child of a name, and only that child's own text.
                + "<device-config><device-type/><device-type>ajax</device-type><embed>x</embed></device-config>"
                + "<library-property><name><b>org.zkoss.theme.preferred</b></name><value>x</value>"
                + "</library-property>"
                + "<client-config><data-handler><name/><name>x</name><script>var x;</script></data-handler>"
                + "</client-config>"
                // ZK abandons the rest of the file at an element it rejects, so this proves none got through.
                + embed("<script>var AFTERREJECTEDMARK=1;</script>")
                + "</zk>");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(res.jars, docroot, tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains("SHAPEREADMARK"), () -> "the project zk.xml was not read: " + r.getHtml());
            assertTrue(r.getHtml().contains("AFTERREJECTEDMARK"),
                    () -> "a setting after the dropped ones must still apply: " + r.getHtml());
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
            assertTrue(engine.configWarning().isPresent(), "the dropped settings must be reported");
        }
        assertTrue(tracker.getAttempts().isEmpty(),
                "isolation was switched off; project classes were loaded: " + tracker.getAttempts());
    }

    @ParameterizedTest(name = "T9 a class-naming library property is not applied [{0}]")
    @MethodSource("variants")
    void classNamingLibraryPropertyIsNotApplied(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk>"
                + "<library-property><name>org.zkoss.ui.script.ScriptErrorListener.class</name>"
                + "<value>org.zkoss.zkpreview.testcanary.ProjectScriptErrorListener</value></library-property>"
                + embed("<script>var CLASSKEYREADMARK=1;</script>")
                + "</zk>");
        write(docroot.resolve("page.zul"), "<zk><button label=\"Hi\"/></zk>");
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        String html = renderOk(res, docroot, "/page.zul", tracker);

        assertTrue(html.contains("CLASSKEYREADMARK"), () -> "the project zk.xml was not read: " + html);
        assertTrue(tracker.getAttempts().isEmpty(),
                "the ScriptErrorListener class must not be loaded: " + tracker.getAttempts());
    }

    /**
     * T9's positive control ({@code doc/testing-guide.md}, "2. Launcher render tests: markers"): the
     * same property and page, set through a {@code metainfo/zk/zk.xml} inside a jar on the classpath,
     * which the launcher passes to ZK unfiltered, does make ZK load the class. So T9's empty tracker
     * means the filter dropped the property, not that the page never reads it.
     */
    @ParameterizedTest(name = "T9 control: the same property in a classpath jar loads the class [{0}]")
    @MethodSource("variants")
    void classNamingLibraryPropertyOnTheClasspathIsLoaded(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<zk><button label=\"Hi\"/></zk>");
        List<File> classpath = withJarredZkXml(res, temp.resolve("probe.jar"), library(
                "org.zkoss.ui.script.ScriptErrorListener.class",
                "org.zkoss.zkpreview.testcanary.ProjectScriptErrorListener"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            engine.renderZul("/page.zul");
        }

        assertTrue(tracker.getAttempts().contains("org.zkoss.zkpreview.testcanary.ProjectScriptErrorListener"),
                () -> "the control route must load the class: " + tracker.getAttempts());
    }

    /**
     * The JDK parser accepts an XML 1.1 file and its {@code &#1;}, but the file ZK reads is written
     * as XML 1.0, where that character is illegal, so ZK's own parser would reject the whole file.
     * Defence in depth, with two layers, so this test stays green while either one holds:
     * <ul>
     *   <li>the overlay ignores an XML 1.1 file as a whole, pinned alone by
     *   {@code ProjectZkXmlOverlayTest.xml11ProjectFileIsIgnoredWithAWarning};</li>
     *   <li>the hooks sit in their own file, which a rejected {@code /WEB-INF/zk.xml} cannot take
     *   along, pinned alone by {@link #rejectedWebInfZkXmlKeepsTheHooks}.</li>
     * </ul>
     */
    @ParameterizedTest(name = "T11 an XML 1.1 zk.xml with a control character keeps isolation [{0}]")
    @MethodSource("variants")
    void xml11ControlCharacterKeepsIsolation(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<?xml version=\"1.1\"?><zk>"
                + "<desktop-config><theme-uri>/css/a&#1;.css</theme-uri></desktop-config>"
                + "</zk>");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        String html = renderOk(res, docroot, "/page.zul", tracker);

        assertTrue(html.contains(PLACEHOLDER), () -> "the bundled PlaceholderInjector must still run: " + html);
        assertTrue(tracker.getAttempts().isEmpty(), "no project class may be loaded: " + tracker.getAttempts());
    }

    /**
     * Whatever makes ZK reject the {@code /WEB-INF/zk.xml} it reads, the isolation hooks must not go
     * with it. The mock context here answers that path with a file ZK cannot parse, standing in for
     * any project file the launcher's own checks let through.
     */
    @ParameterizedTest(name = "T11 a /WEB-INF/zk.xml that ZK rejects keeps the isolation hooks [{0}]")
    @MethodSource("variants")
    void rejectedWebInfZkXmlKeepsTheHooks(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path rejected = temp.resolve("rejected-zk.xml");
        write(rejected, "<zk><desktop-config>");
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = engineServingWebInfZkXml(res, docroot, rejected.toUri().toURL(), tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
        }
        assertTrue(tracker.getAttempts().isEmpty(), "no project class may be loaded: " + tracker.getAttempts());
    }

    /**
     * A {@code metainfo/zk/zk.xml} inside a jar on the classpath (a dependency's) reaches ZK
     * unfiltered, before {@code /WEB-INF/zk.xml}, and a library property set there outranks the
     * system property the launcher sets. Pointing {@code org.zkoss.zk.config.path} elsewhere
     * therefore drops the hooks, so the engine must refuse to start rather than render without them.
     */
    @ParameterizedTest(name = "T11 a classpath jar zk.xml that moves the config path stops the engine [{0}]")
    @MethodSource("variants")
    void classpathConfigPathStopsTheEngine(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        write(docroot.resolve("WEB-INF/elsewhere.xml"), "<zk/>");
        List<File> classpath = withJarredZkXml(res, temp.resolve("probe.jar"),
                library("org.zkoss.zk.config.path", "/WEB-INF/elsewhere.xml"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> RenderEngineFactory.create(classpath, docroot, tracker).close());

        assertTrue(refused.getMessage().contains("isolation hooks"), refused::getMessage);
        assertTrue(tracker.getAttempts().isEmpty(), "no project class may be loaded: " + tracker.getAttempts());
    }

    /**
     * #116: the project's own classpath file (a compiled-output or resource-root directory) is
     * filtered like {@code WEB-INF/zk.xml}, so the same setting no longer moves the config path.
     */
    @ParameterizedTest(name = "T11 a project classpath zk.xml cannot move the config path [{0}]")
    @MethodSource("variants")
    void projectClasspathConfigPathIsNotApplied(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        write(docroot.resolve("WEB-INF/elsewhere.xml"), "<zk/>");
        List<File> classpath = withClasspathZkXml(res, temp.resolve("classes"),
                library("org.zkoss.zk.config.path", "/WEB-INF/elsewhere.xml"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
        }
        assertTrue(tracker.getAttempts().isEmpty(), "no project class may be loaded: " + tracker.getAttempts());
    }

    /**
     * The launcher points {@code org.zkoss.zk.config.path} at the hooks even when the JVM was started
     * with another value: a {@code -D} must not be a way to run the preview without them.
     */
    @ParameterizedTest(name = "T11 a config path set on the command line cannot move the hooks [{0}]")
    @MethodSource("variants")
    void commandLineConfigPathCannotMoveTheHooks(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);
        String configPathBefore = System.getProperty(CONFIG_PATH_PROPERTY);
        System.setProperty(CONFIG_PATH_PROPERTY, "/elsewhere");
        try {
            String html = renderOk(res, docroot, "/page.zul", tracker);

            assertTrue(html.contains(PLACEHOLDER), () -> "the bundled PlaceholderInjector must still run: " + html);
        } finally {
            restoreSystemProperty(CONFIG_PATH_PROPERTY, configPathBefore);
        }
        assertTrue(tracker.getAttempts().isEmpty(), "no project class may be loaded: " + tracker.getAttempts());
    }

    // ---- T12: the project's classpath metainfo/zk/zk.xml (#116) --------------------------------

    /**
     * The two routes the issue names, a {@code <listener>} and a class-valued library property, in
     * a classes directory as the plugin hands it over; the {@code <embed>} proves the file was read.
     */
    @ParameterizedTest(name = "T12 a project classpath zk.xml keeps its allowed settings, not its classes [{0}]")
    @MethodSource("variants")
    void projectClasspathZkXmlIsFiltered(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        List<File> classpath = withClasspathZkXml(res, temp.resolve("classes"),
                embed("<script>var CLASSPATHREADMARK=1;</script>")
                        + library("org.zkoss.ui.script.ScriptErrorListener.class",
                                "org.zkoss.zkpreview.testcanary.ProjectScriptErrorListener")
                        + "<listener><listener-class>org.zkoss.zkpreview.testcanary.ProjectListener"
                        + "</listener-class></listener>");
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains("CLASSPATHREADMARK"),
                    () -> "the classpath zk.xml was not read: " + r.getHtml());
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
        }
        assertTrue(tracker.getAttempts().isEmpty(),
                "no project class may be loaded, but these were: " + tracker.getAttempts());
    }

    /**
     * The shape the plugin hands over (FR-7): the compiled-output root and the resource root both
     * hold the project's {@code zk.xml}, under the same config name. Both copies must be filtered.
     */
    @ParameterizedTest(name = "T12 the same zk.xml in the output and resource roots is filtered in both [{0}]")
    @MethodSource("variants")
    void projectClasspathZkXmlInOutputAndResourceRootsIsFiltered(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        List<File> classpath = withClasspathZkXml(res, temp.resolve("classes"),
                embed("<script>var TWOROOTSREADMARK=1;</script>")
                        + "<listener><listener-class>org.zkoss.zkpreview.testcanary.ProjectListener"
                        + "</listener-class></listener>");
        Path resources = temp.resolve("resources");
        write(resources.resolve("metainfo/zk/zk.xml"),
                Files.readString(temp.resolve("classes/metainfo/zk/zk.xml"), StandardCharsets.UTF_8));
        classpath.add(resources.toFile());
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains("TWOROOTSREADMARK"),
                    () -> "the classpath zk.xml was not read: " + r.getHtml());
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
        }
        assertTrue(tracker.getAttempts().isEmpty(),
                "no project class may be loaded, but these were: " + tracker.getAttempts());
    }

    /**
     * #120: after a saved edit and before a build, the output root still holds the old copy of a
     * {@code metainfo/zk} file and the resource root the new one, under the same name. ZK keeps one
     * file per {@code <config-name>}, the one found last, and the plugin puts the resource roots after
     * the output roots, so the saved copy applies without a build.
     */
    @ParameterizedTest(name = "T12 the resource root's copy wins over the output root's stale one [{0}]")
    @MethodSource("variants")
    void resourceRootCopyWinsOverStaleOutputCopy(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        Path resources = temp.resolve("resources");
        write(classes.resolve(CLASSPATH_ZK_XML), probeZkXml(embed("<script>var STALEZKXMLMARK=1;</script>")));
        write(resources.resolve(CLASSPATH_ZK_XML), probeZkXml(embed("<script>var SAVEDZKXMLMARK=1;</script>")));
        write(classes.resolve(CLASSPATH_CONFIG_XML), probeConfigXml("STALECONFIGMARK"));
        write(resources.resolve(CLASSPATH_CONFIG_XML), probeConfigXml("SAVEDCONFIGMARK"));
        List<File> classpath = plus(res, classes);
        classpath.add(resources.toFile());

        RenderResult r = render(classpath, docroot, new ForbiddenLoadTracker(CANARY_PREFIX));

        assertRendered(r, "SAVEDZKXMLMARK", "the resource root's zk.xml was not applied");
        assertRendered(r, "SAVEDCONFIGMARK", "the resource root's config.xml was not applied");
        assertFalse(r.getHtml().contains("STALEZKXMLMARK"), "the output root's stale zk.xml was applied");
        assertFalse(r.getHtml().contains("STALECONFIGMARK"), "the output root's stale config.xml was applied");
    }

    /** The shape issue #116 reported: a config name and a listener, with no {@code <depends>}. */
    @ParameterizedTest(name = "T12 a classpath zk.xml without depends does not run its listener [{0}]")
    @MethodSource("variants")
    void projectClasspathZkXmlWithoutDependsDoesNotRunItsListener(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_ZK_XML), "<zk><config-name>repro</config-name>"
                + embed("<script>var NODEPENDSREADMARK=1;</script>")
                + "<listener><listener-class>org.zkoss.zkpreview.testcanary.ProjectListener</listener-class>"
                + "</listener></zk>");
        List<File> classpath = plus(res, classes);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains("NODEPENDSREADMARK"),
                    () -> "the classpath zk.xml was not read: " + r.getHtml());
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
        }
        assertTrue(tracker.getAttempts().isEmpty(),
                "no project class may be loaded, but these were: " + tracker.getAttempts());
    }

    /**
     * ZK aborts every classpath {@code zk.xml}, its own included, at one without a config name, so
     * the launcher drops such a file and the page still renders with ZK's theme setup.
     */
    @ParameterizedTest(name = "T12 a classpath zk.xml without a config name is dropped [{0}]")
    @MethodSource("variants")
    void projectClasspathZkXmlWithoutConfigNameIsDropped(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_ZK_XML), "<zk><listener><listener-class>"
                + "org.zkoss.zkpreview.testcanary.ProjectListener</listener-class></listener></zk>");
        List<File> classpath = plus(res, classes);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> describe(r));
            assertTrue(r.getHtml().contains(PLACEHOLDER), r::getHtml);
        }
        assertTrue(tracker.getAttempts().isEmpty(),
                "no project class may be loaded, but these were: " + tracker.getAttempts());
    }

    // ---- T13: the project's classpath metainfo/zk/config.xml and lang-addon.xml (#118) ---------

    /**
     * The issue's shape: a root named {@code <config>} and no {@code <depends>}. ZK parses the
     * listener on every bootstrap; the {@code <embed>} the zk.xml allow-list keeps proves the file
     * was read.
     */
    @ParameterizedTest(name = "T13 a project config.xml keeps its allowed settings, not its listener [{0}]")
    @MethodSource("variants")
    void projectConfigXmlIsFiltered(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_CONFIG_XML), probeConfigXml("CONFIGXMLREADMARK"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = render(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, "CONFIGXMLREADMARK", "the classpath config.xml was not read"),
                () -> assertRendered(r, PLACEHOLDER, "the isolation hooks were lost"));
    }

    /**
     * The message loader runs while ZK loads the add-on, before any page; the component it defines
     * must still render. Without the definition the page fails on the unknown {@code <probebox>}.
     */
    @ParameterizedTest(name = "T13 a project lang-addon.xml keeps its components, not its message loader [{0}]")
    @MethodSource("variants")
    void projectLangAddonKeepsItsComponentsButNotItsMessageLoader(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBEBOX_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_ADDON), probeLangAddon(
                "<message-loader-class>org.zkoss.zkpreview.testcanary.ProjectMessageLoader</message-loader-class>"
                        + probeboxDefinition("")));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = render(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBEBOX_MARK, "the probebox definition did not apply"));
    }

    /**
     * A definition's composer is resolved at render time, through the isolation hooks' ui factory.
     * The control renders with controllers on, where the same definition does reach the class.
     */
    @ParameterizedTest(name = "T13 the composer a lang-addon component applies is not loaded [{0}]")
    @MethodSource("variants")
    void projectLangAddonComponentComposerIsNotLoaded(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBEBOX_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_ADDON), probeLangAddon(probeboxDefinition(
                "<component-apply>org.zkoss.zkpreview.testcanary.CanaryComposer</component-apply>")));
        List<File> classpath = plus(res, classes);
        ForbiddenLoadTracker isolated = new ForbiddenLoadTracker(CANARY_PREFIX);
        ForbiddenLoadTracker controllersOn = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = render(classpath, docroot, isolated);
        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, controllersOn,
                ControllerPolicy.of(true, 30))) {
            engine.renderZul("/page.zul");
        }

        assertNoProjectClassLoaded(isolated);
        assertRendered(r, PROBEBOX_MARK, "the probebox definition did not apply");
        assertTrue(controllersOn.getAttempts().contains("org.zkoss.zkpreview.testcanary.CanaryComposer"),
                () -> "control: with controllers on, the definition's composer must be resolved, but these were: "
                        + controllersOn.getAttempts());
    }

    /**
     * ZK's {@code ClassLocator} reads every component's name while it orders the add-ons, outside any
     * try, when the add-on has no {@code <depends>}: one nameless component would abort every classpath
     * add-on. The launcher drops that component and keeps the rest of the file.
     */
    @ParameterizedTest(name = "T13 a nameless lang-addon component is dropped, the rest still applies [{0}]")
    @MethodSource("variants")
    void projectLangAddonComponentWithoutANameIsDropped(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBEBOX_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_ADDON), probeLangAddon(
                "<component><extends>div</extends></component>" + probeboxDefinition("")));

        RenderResult r = render(plus(res, classes), docroot, new ForbiddenLoadTracker(CANARY_PREFIX));

        assertRendered(r, PROBEBOX_MARK, "the probebox definition did not apply");
    }

    /**
     * ZK's {@code DefinitionLoaders.parseLang} throws on a {@code <zscript>} with an empty
     * {@code language} before it reads the add-on's components, so the whole add-on would be lost.
     * The launcher drops that zscript and keeps the rest of the file.
     */
    @ParameterizedTest(name = "T13 a lang-addon zscript with an empty language is dropped, the rest still applies [{0}]")
    @MethodSource("variants")
    void projectLangAddonZscriptWithAnEmptyLanguageIsDropped(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBEBOX_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_ADDON), probeLangAddon(
                "<zscript language=\"\">String unused;</zscript>" + probeboxDefinition("")));

        RenderResult r = render(plus(res, classes), docroot, new ForbiddenLoadTracker(CANARY_PREFIX));

        assertRendered(r, PROBEBOX_MARK, "the probebox definition did not apply");
    }

    /**
     * A documented residual (spec section 2.9): a kept component may redefine a stock one with a project
     * {@code <component-class>}, so a page that names no project class can still ask for one. The case
     * pins when ZK asks for the class; the tracker refuses it, so it does not show what would run.
     */
    @ParameterizedTest(name = "T13 residual: a lang-addon component-class on a stock component is asked for [{0}]")
    @MethodSource("variants")
    void projectLangAddonComponentClassOnAStockComponentIsAskedFor(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<zk><div/></zk>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_ADDON), probeLangAddon(
                "<component><component-name>div</component-name><extends>div</extends>"
                        + "<component-class>" + CANARY_COMPONENT_CLASS + "</component-class>"
                        + "</component>"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        List<String> askedAtBootstrap;
        RenderResult r;
        try (RenderEngine engine = RenderEngineFactory.create(plus(res, classes), docroot, tracker)) {
            askedAtBootstrap = tracker.getAttempts();
            r = engine.renderZul("/page.zul");
        }

        List<String> asked = tracker.getAttempts();
        List<String> askedAtRender = asked.subList(askedAtBootstrap.size(), asked.size());
        assertAll(
                () -> assertTrue(askedAtBootstrap.contains(CANARY_COMPONENT_CLASS),
                        () -> "ZK loads a kept component-class while it loads the add-on: " + askedAtBootstrap),
                () -> assertTrue(askedAtRender.contains(CANARY_COMPONENT_CLASS),
                        () -> "a page that names only <div> must ask for the redefined class: " + askedAtRender),
                () -> assertFalse(r.isSuccess(), "the tracker refuses the class, so the render must fail"));
    }

    /**
     * A look-only library property is kept, as in {@code zk.xml}; the marker is the T10 {@code mold}
     * one, and the control renders the same add-on without the property.
     */
    @ParameterizedTest(name = "T13 a lang-addon look-only library property changes the rendered page [{0}]")
    @MethodSource("variants")
    void projectLangAddonLookOnlyLibraryPropertyApplies(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        String page = "<zk><groupbox><caption label=\"G\"/></groupbox><probebox/></zk>\n";
        Path withProperty = temp.resolve("with");
        Path control = temp.resolve("control");
        write(withProperty.resolve("docroot/page.zul"), page);
        write(control.resolve("docroot/page.zul"), page);
        write(withProperty.resolve("classes").resolve(CLASSPATH_LANG_ADDON),
                probeLangAddon(library("org.zkoss.zul.Groupbox.mold", "3d") + probeboxDefinition("")));
        write(control.resolve("classes").resolve(CLASSPATH_LANG_ADDON), probeLangAddon(probeboxDefinition("")));

        RenderResult r = render(plus(res, withProperty.resolve("classes")), withProperty.resolve("docroot"), null);
        RenderResult controlRender = render(plus(res, control.resolve("classes")), control.resolve("docroot"), null);

        assertRendered(controlRender, PROBEBOX_MARK, "control: the probebox definition did not apply");
        assertFalse(controlRender.getHtml().contains(GROUPBOX_3D_MARK),
                () -> "control: the marker must depend on the property: " + controlRender.getHtml());
        assertRendered(r, GROUPBOX_3D_MARK, "the lang-addon library property was not applied");
        assertRendered(r, PROBEBOX_MARK, "with the property, the probebox definition did not apply");
    }

    /**
     * A kept lang-addon {@code <zscript>} runs when ZK creates a page's zscript interpreter
     * ({@code PageImpl.getInterpreter}), so only on a page whose own zscript runs: not at bootstrap
     * and not on a page with only EL and bindings. A one-off manual run, which this test does not
     * repeat, gave the same moments on both variants with the probe packaged in a jar (which
     * reaches ZK unfiltered) before {@code <zscript>} was kept.
     */
    @ParameterizedTest(name = "T13 a lang-addon zscript runs only on a page with zscript [{0}]")
    @MethodSource("variants")
    void projectLangAddonZscriptRunsOnlyOnAPageWithZscript(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_ADDON), probeLangAddon(ZSCRIPT_PROBE));

        List<String> runs = langAddonZscriptRunsPerMoment(plus(res, classes), temp.resolve("docroot"));

        assertEquals(List.of("", "", "x", "x"), runs,
                "runs after bootstrap, a page without zscript, a page with zscript, the first page again");
    }

    /**
     * How often the {@link #ZSCRIPT_PROBE} has run, read after each moment on one engine: bootstrap,
     * a page without zscript, a page with a {@code <zscript>} block, and the first page again.
     */
    private static List<String> langAddonZscriptRunsPerMoment(List<File> classpath, Path docroot) throws Exception {
        write(docroot.resolve("plain.zul"), NO_ZSCRIPT_PAGE);
        write(docroot.resolve("zscript.zul"), ZSCRIPT_PAGE);
        System.clearProperty(ZSCRIPT_PROBE_KEY);
        List<String> runs = new ArrayList<>();
        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot,
                new ForbiddenLoadTracker(CANARY_PREFIX))) {
            runs.add(System.getProperty(ZSCRIPT_PROBE_KEY, ""));
            assertRendered(engine.renderZul("/plain.zul"), PLACEHOLDER, "the page without zscript did not render");
            runs.add(System.getProperty(ZSCRIPT_PROBE_KEY, ""));
            assertRendered(engine.renderZul("/zscript.zul"), PAGE_ZSCRIPT_MARK, "the page's own zscript did not run");
            runs.add(System.getProperty(ZSCRIPT_PROBE_KEY, ""));
            assertRendered(engine.renderZul("/plain.zul"), PLACEHOLDER, "the page without zscript did not render");
            runs.add(System.getProperty(ZSCRIPT_PROBE_KEY, ""));
        } finally {
            System.clearProperty(ZSCRIPT_PROBE_KEY);
        }
        return runs;
    }

    /** The shape the plugin hands over (FR-7): both roots hold both files, under the same names. */
    @ParameterizedTest(name = "T13 the same config.xml and lang-addon.xml in both roots are filtered in both [{0}]")
    @MethodSource("variants")
    void projectConfigXmlAndLangAddonInOutputAndResourceRootsAreFiltered(Variants.Named variant,
            @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBEBOX_PAGE);
        String langAddon = probeLangAddon(
                "<message-loader-class>org.zkoss.zkpreview.testcanary.ProjectMessageLoader</message-loader-class>"
                        + probeboxDefinition(""));
        List<File> classpath = new ArrayList<>(res.jars);
        for (String root : List.of("classes", "resources")) {
            write(temp.resolve(root).resolve(CLASSPATH_CONFIG_XML), probeConfigXml("TWOROOTSCONFIGMARK"));
            write(temp.resolve(root).resolve(CLASSPATH_LANG_ADDON), langAddon);
            classpath.add(temp.resolve(root).toFile());
        }
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = render(classpath, docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, "TWOROOTSCONFIGMARK", "the classpath config.xml was not read"),
                () -> assertRendered(r, PROBEBOX_MARK, "the probebox definition did not apply"));
    }

    // ---- T14: the project's lang.xml, logback configuration and META-INF/services (#143) -------

    /**
     * The issue's shape: ZK creates a language's renderer while it loads {@code lang.xml}, before
     * any page. The language must still work: a lang-addon component in it still renders.
     */
    @ParameterizedTest(name = "T14 a project lang.xml defines its language, not its renderer [{0}]")
    @MethodSource("variants")
    void projectLangXmlDefinesItsLanguageButNotItsRenderer(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBE_LANGUAGE_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"));
        write(classes.resolve(CLASSPATH_LANG_ADDON), "<language-addon><addon-name>zkpreviewprobe</addon-name>"
                + "<language-name>" + PROBE_LANGUAGE + "</language-name>" + probeLanguageBoxDefinition()
                + "</language-addon>");
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBEBOX_MARK, "the probe language's add-on component did not render"));
    }

    /**
     * Everything else in a {@code lang.xml} that ZK creates, initialises or applies to the JVM while
     * it loads the language, in the shape the plugin hands over (both roots hold the file). The
     * component the file defines still renders.
     */
    @ParameterizedTest(name = "T14 a project lang.xml in both roots runs none of the classes it names [{0}]")
    @MethodSource("variants")
    void projectLangXmlInBothRootsRunsNoneOfTheClassesItNames(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBE_LANGUAGE_PAGE);
        String langXml = "<?taglib uri=\"http://zkpreview.example/probe.tld\" prefix=\"probe\"?>" + probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + "<version><version-class>org.zkoss.zkpreview.testcanary.ProjectVersion</version-class>"
                        + "<version-uid>1.0</version-uid></version>"
                        + "<message-loader-class>org.zkoss.zkpreview.testcanary.ProjectMessageLoader"
                        + "</message-loader-class>"
                        + "<treebuilder-class>org.zkoss.zkpreview.testcanary.ProjectTreeBuilder</treebuilder-class>"
                        + "<macro-template><macro-class>org.zkoss.zkpreview.testcanary.ProjectMacro</macro-class>"
                        + "</macro-template>"
                        + "<native-template><native-class>org.zkoss.zkpreview.testcanary.ProjectNative</native-class>"
                        + "</native-template>"
                        + "<shadow-template><shadow-class>org.zkoss.zkpreview.testcanary.ProjectShadow</shadow-class>"
                        + "</shadow-template>"
                        + "<system-property><name>" + LANG_XML_PROPERTY_KEY + "</name><value>set</value>"
                        + "</system-property>"
                        + probeLanguageBoxDefinition());
        List<File> classpath = new ArrayList<>(res.jars);
        for (String root : List.of("classes", "resources")) {
            write(temp.resolve(root).resolve(CLASSPATH_LANG_XML), langXml);
            classpath.add(temp.resolve(root).toFile());
        }
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);
        String before = System.getProperty(LANG_XML_PROPERTY_KEY);

        RenderResult r;
        String propertyAfterBootstrap;
        try {
            r = renderReportingAskedClasses(classpath, docroot, tracker);
            propertyAfterBootstrap = System.getProperty(LANG_XML_PROPERTY_KEY);
        } finally {
            restoreSystemProperty(LANG_XML_PROPERTY_KEY, before);
        }

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBEBOX_MARK, "the probe language's component did not render"),
                () -> assertNull(propertyAfterBootstrap, "the lang.xml system property must not be set"));
    }

    /**
     * ZK's {@code DefinitionLoaders} rethrows a {@code lang.xml} it refuses, which stops the whole
     * engine; the launcher leaves such a file out instead. This one lacks the renderer ZK requires.
     */
    @ParameterizedTest(name = "T14 a project lang.xml ZK would refuse is left out, pages still render [{0}]")
    @MethodSource("variants")
    void projectLangXmlThatZkWouldRefuseIsLeftOut(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(""));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertRendered(r, PLACEHOLDER, "the page did not render");
    }

    /**
     * ZK builds a {@code <macro-uri>} component from the language's macro template while it loads
     * the language, and stops on a language without one; the template keeps working with ZK's own
     * macro class in place of the project's.
     */
    @ParameterizedTest(name = "T14 a project lang.xml macro component renders with ZK''s macro class [{0}]")
    @MethodSource("variants")
    void projectLangXmlMacroComponentRendersWithZksMacroClass(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"),
                "<zk xmlns:p=\"" + PROBE_LANGUAGE_NAMESPACE + "\"><p:probemacro/></zk>\n");
        write(docroot.resolve("probe-macro.zul"), "<label value=\"" + PROBE_MACRO_MARK + "\"/>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + "<macro-template><macro-class>org.zkoss.zkpreview.testcanary.ProjectMacro</macro-class>"
                        + "</macro-template>"
                        + "<component><component-name>probemacro</component-name>"
                        + "<macro-uri>/probe-macro.zul</macro-uri></component>"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBE_MACRO_MARK, "the macro component did not render its page"));
    }

    /**
     * A project that ships a copy of ZK's own zul language replaces it, since ZK keeps the later
     * loaded of two languages with one name, and the plugin puts the project directories last on
     * the launcher classpath (this test does the same, through {@link #plus}). The copy must keep
     * zul's message loader, or the client loses the {@code msgzul} messages.
     */
    @ParameterizedTest(name = "T14 a project copy of ZK''s zul lang.xml keeps the zul messages [{0}]")
    @MethodSource("variants")
    void projectCopyOfZulLangXmlKeepsTheZulMessages(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<zk><datebox/></zk>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), stockZulLangXml(res));

        try (Served served = Served.start(plus(res, classes), docroot, null)) {
            String page = served.get("/page.zul").body();
            Matcher wpd = ZUL_LANG_WPD_URL.matcher(page);
            assertTrue(wpd.find(), () -> "the page links no zul.lang.wpd: " + page);
            String messages = served.get(wpd.group()).body();
            assertTrue(messages.contains(ZUL_MESSAGE_KEY), () -> "zul.lang.wpd lacks the zul messages: " + messages);
        }
    }

    /** A page in the project's language gets its {@code native} elements from the language's native template. */
    @ParameterizedTest(name = "T14 a page in a project lang.xml language renders native elements [{0}]")
    @MethodSource("variants")
    void pageInAProjectLangXmlLanguageRendersNativeElements(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<?page language=\"" + PROBE_LANGUAGE + "\"?>\n"
                + "<probebox xmlns:n=\"native\"><n:fieldset title=\"" + PROBE_NATIVE_MARK + "\"/></probebox>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + "<native-template><native-class>org.zkoss.zkpreview.testcanary.ProjectNative</native-class>"
                        + "</native-template>"
                        + probeLanguageBoxDefinition()));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBE_NATIVE_MARK, "the native element did not render"));
    }

    /** A page in the project's language gets its text from the language's label template. */
    @ParameterizedTest(name = "T14 a page in a project lang.xml language renders its text as labels [{0}]")
    @MethodSource("variants")
    void pageInAProjectLangXmlLanguageRendersItsTextAsLabels(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<?page language=\"" + PROBE_LANGUAGE + "\"?>\n"
                + "<probebox>" + PROBE_LABEL_MARK + "</probebox>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + probeLabelTemplate("<component-attribute>value</component-attribute>")
                        + probeLanguageBoxDefinition() + probeLanguageLabelDefinition()));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, "value:'" + PROBE_LABEL_MARK + "'", "the text did not render as a label"));
    }

    /**
     * ZK stops on a label template without a component attribute, which ZK requires; the launcher
     * leaves that template out instead, and the rest of the language still works.
     */
    @ParameterizedTest(name = "T14 a project lang.xml label template ZK would refuse is left out [{0}]")
    @MethodSource("variants")
    void projectLangXmlLabelTemplateThatZkWouldRefuseIsLeftOut(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBE_LANGUAGE_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + probeLabelTemplate("") + probeLanguageBoxDefinition() + probeLanguageLabelDefinition()));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBEBOX_MARK, "the probe language's component did not render"));
    }

    /**
     * ZK skips a {@code lang.xml} whose {@code <zk-version>} is newer than the running ZK
     * ({@code ConfigParser.checkVersion}), so the preview does too: its language does not exist.
     * The launcher hands ZK the file without a notice, so it is ZK's check that skipped it, not the
     * launcher dropping it.
     */
    @ParameterizedTest(name = "T14 a project lang.xml that needs a newer ZK is skipped as ZK skips it [{0}]")
    @MethodSource("variants")
    void projectLangXmlThatNeedsANewerZkIsSkipped(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<?page language=\"" + PROBE_LANGUAGE + "\"?>\n<probebox/>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + "<version><zk-version>99.0.0</zk-version>"
                        + "<version-class>org.zkoss.zkpreview.testcanary.ProjectVersion</version-class>"
                        + "<version-uid>1.0</version-uid></version>"
                        + probeLanguageBoxDefinition()));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderWithStderr rendered = renderCapturingStderr(plus(res, classes), docroot, tracker);

        RenderResult r = rendered.result();
        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertTrue(!r.isSuccess() && r.getError().getMessage().contains(PROBE_LANGUAGE),
                        () -> "the page must fail on the missing language, but "
                                + (r.isSuccess() ? "it rendered" : "got: " + r.getError().getMessage())),
                () -> assertNoLangXmlNotice(rendered.stderr(), classes));
    }

    /**
     * A {@code <dynamic-tag>} names only the component ZK creates for an element the language does
     * not define ({@code DefinitionLoaders.parseDynamicTag}), so a page in the language keeps
     * rendering such elements.
     */
    @ParameterizedTest(name = "T14 a project lang.xml dynamic tag renders unknown elements [{0}]")
    @MethodSource("variants")
    void projectLangXmlDynamicTagRendersUnknownElements(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), "<?page language=\"" + PROBE_LANGUAGE + "\"?>\n"
                + "<probebox><probeunknowntag/></probebox>\n");
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + "<dynamic-tag><component-name>probebox</component-name></dynamic-tag>"
                        + probeLanguageBoxDefinition()));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PROBEBOX_MARK, "the page with an unknown element did not render"));
    }

    /**
     * ZK stops on a {@code <dynamic-tag>} without a {@code <component-name>}
     * ({@code IDOMs.getRequiredElementValue}); the launcher leaves that tag out with a notice, and
     * the rest of the language still works.
     */
    @ParameterizedTest(name = "T14 a project lang.xml dynamic tag ZK would refuse is left out [{0}]")
    @MethodSource("variants")
    void projectLangXmlDynamicTagThatZkWouldRefuseIsLeftOut(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), PROBE_LANGUAGE_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>"
                        + "<dynamic-tag><reserved-attribute>probe</reserved-attribute></dynamic-tag>"
                        + probeLanguageBoxDefinition()));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderWithStderr rendered = renderCapturingStderr(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(rendered.result(), PROBEBOX_MARK, "the probe language's component did not render"),
                () -> assertLangXmlNotice(rendered.stderr(), classes, "<dynamic-tag>"));
    }

    /**
     * A device type other than ZK's own exists only through a project's {@code <device-class>},
     * which the preview never creates (#118), so ZK would stop on the language
     * ({@code DeviceNotFoundException}); the launcher leaves the file out with a notice instead.
     */
    @ParameterizedTest(name = "T14 a project lang.xml for a project device type is left out [{0}]")
    @MethodSource("variants")
    void projectLangXmlForAProjectDeviceTypeIsLeftOut(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(CLASSPATH_CONFIG_XML), "<config><config-name>zkpreviewprobe</config-name>"
                + "<device-config><device-type>probedevice</device-type>"
                + "<device-class>org.zkoss.zkpreview.testcanary.ProjectDevice</device-class></device-config>"
                + "</config>");
        write(classes.resolve(CLASSPATH_LANG_XML), probeLangXml(
                "<renderer-class>org.zkoss.zkpreview.testcanary.ProjectRenderer</renderer-class>")
                .replace("<device-type>ajax</device-type>", "<device-type>probedevice</device-type>"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderWithStderr rendered = renderCapturingStderr(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(rendered.result(), PLACEHOLDER, "the page did not render"),
                () -> assertLangXmlNotice(rendered.stderr(), classes, "probedevice"));
    }

    /**
     * ZK's idom {@code SAXBuilder} asks the JDK for a {@code SAXParserFactory} through the context
     * class loader while ZK starts, and the JDK creates the provider a services file names.
     */
    @ParameterizedTest(name = "T14 a project META-INF/services file is not read [{0}]")
    @MethodSource("variants")
    void projectServicesFileIsNotRead(Variants.Named variant, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve("META-INF/services/javax.xml.parsers.SAXParserFactory"),
                "org.zkoss.zkpreview.testcanary.ProjectSaxParserFactory\n");
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PLACEHOLDER, "the page did not render"));
    }

    /**
     * Logback configures itself from the first configuration file on the classpath when ZK first
     * logs, and creates the appenders it names. Only logback's own classpath has it, so this case
     * runs on that one: ZK 10.1.0-jakarta with logback-classic 1.4.14
     * ({@code src/test/resources/poms/logback-classpath.xml}). Both XML file names logback looks up
     * are given, so hiding only the first one would load the second one's appender.
     */
    @Test
    void projectLogbackConfigurationIsNotRead(@TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = ZkClasspathResolver.resolveLogback();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve("logback-test.xml"), logbackConfiguration("ProjectTestAppender"));
        write(classes.resolve("logback.xml"), logbackConfiguration("ProjectAppender"));
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PLACEHOLDER, "the page did not render"));
    }

    /**
     * log4j2 starts when ZK first logs and loads the classes these files name: a configuration's
     * plugin attribute, the plugin cache's every entry, a {@code log4j2.component.properties}
     * class property and a provider's context factory. Each case's file is the project's only
     * one. Only the jakarta variant's classpath has log4j2 (log4j-slf4j-impl 2.19.0, from
     * {@code manual-test/pom.xml}), so these run on that one.
     */
    static Stream<Object[]> log4j2Files() throws IOException {
        return Stream.of(
                new Object[]{"log4j2.xml", utf8("<Configuration><Appenders><JDBC name=\"PROBE\" tableName=\"probe\">"
                        + "<ConnectionFactory class=\"org.zkoss.zkpreview.testcanary.ProjectConnectionFactory\""
                        + " method=\"getConnection\"/><Column name=\"message\" pattern=\"%m\"/></JDBC></Appenders>"
                        + "<Loggers><Root level=\"info\"><AppenderRef ref=\"PROBE\"/></Root></Loggers>"
                        + "</Configuration>")},
                new Object[]{"META-INF/org/apache/logging/log4j/core/config/plugins/Log4j2Plugins.dat",
                        log4j2PluginCache("org.zkoss.zkpreview.testcanary.ProjectLookup")},
                new Object[]{"log4j2.component.properties",
                        utf8("log4j2.loggerContextFactory=org.zkoss.zkpreview.testcanary.ProjectContextFactory\n")},
                new Object[]{"META-INF/log4j-provider.properties", utf8("Log4jAPIVersion=2.6.0\nFactoryPriority=5\n"
                        + "LoggerContextFactory=org.zkoss.zkpreview.testcanary.ProviderContextFactory\n")});
    }

    @ParameterizedTest(name = "T14 a project {0} is not read by log4j2")
    @MethodSource("log4j2Files")
    void projectLog4j2FileIsNotRead(String name, byte[] content, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = ZkClasspathResolver.resolveJakarta();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(name), content);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PLACEHOLDER, "the page did not render"));
    }

    /**
     * log4j 1.x configures itself from {@code log4j.xml}, else {@code log4j.properties}, when ZK
     * first logs, and creates the appenders it names. Each case's file is the project's only one.
     * The javax variant has log4j 1.x only when it resolves from the local zk9support project, so
     * these run on a fixed classpath instead: ZK 10.1.0-jakarta with log4j 1.2.17 through
     * slf4j-log4j12 1.7.25 ({@code src/test/resources/poms/log4j1-classpath.xml}).
     */
    static Stream<Object[]> log4j1Files() {
        return Stream.of(
                new Object[]{"log4j.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<!DOCTYPE log4j:configuration SYSTEM \"log4j.dtd\">"
                        + "<log4j:configuration xmlns:log4j=\"http://jakarta.apache.org/log4j/\">"
                        + "<appender name=\"PROBE\" class=\"org.zkoss.zkpreview.testcanary.ProjectXmlAppender\"/>"
                        + "<root><priority value=\"info\"/><appender-ref ref=\"PROBE\"/></root>"
                        + "</log4j:configuration>"},
                new Object[]{"log4j.properties", "log4j.rootLogger=INFO, PROBE\n"
                        + "log4j.appender.PROBE=org.zkoss.zkpreview.testcanary.ProjectPropertiesAppender\n"});
    }

    @ParameterizedTest(name = "T14 a project {0} is not read by log4j 1.x")
    @MethodSource("log4j1Files")
    void projectLog4j1FileIsNotRead(String name, String content, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = ZkClasspathResolver.resolveLog4j1();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        Path docroot = temp.resolve("docroot");
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        Path classes = temp.resolve("classes");
        write(classes.resolve(name), content);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        RenderResult r = renderReportingAskedClasses(plus(res, classes), docroot, tracker);

        assertAll(() -> assertNoProjectClassLoaded(tracker),
                () -> assertRendered(r, PLACEHOLDER, "the page did not render"));
    }

    // ---- T6: no project file -------------------------------------------------------------------

    @ParameterizedTest(name = "T6 without a zk.xml the page renders as before, with no notice [{0}]")
    @MethodSource("variants")
    void withoutZkXmlNothingChanges(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        write(docroot.resolve("page.zul"), VIEWMODEL_PAGE);
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(CANARY_PREFIX);

        try (Served served = Served.start(res, docroot, tracker)) {
            assertTrue(served.engine.configWarning().isEmpty(), () -> "" + served.engine.configWarning());
            HttpResponse<String> page = served.get("/page.zul");
            assertEquals(200, page.statusCode(), page::body);
            assertTrue(page.body().contains(PLACEHOLDER), page::body);
            assertFalse(page.body().contains(NOTICE_ID), page::body);
        }
        assertTrue(tracker.getAttempts().isEmpty(), "" + tracker.getAttempts());
    }

    // ---- T7: the launcher keeps owning freshness -----------------------------------------------

    @ParameterizedTest(name = "T7 a project checkPeriod cannot make the preview serve a stale edit [{0}]")
    @MethodSource("variants")
    void projectCheckPeriodCannotMakeEditsStale(Variants.Named variant, @TempDir Path docroot) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        writeZkXml(docroot, "<zk>"
                + "<library-property><name>org.zkoss.util.resource.checkPeriod</name><value>60</value>"
                + "</library-property>"
                + "<desktop-config><file-check-period>60</file-check-period></desktop-config>"
                + embed("<script>var FRESHREADMARK=1;</script>")
                + "</zk>");
        Path zul = docroot.resolve("page.zul");
        long baseMtime = System.currentTimeMillis() - 60_000;

        try (Served served = Served.start(res, docroot)) {
            writeWithMtime(zul, "<zk><button/></zk>", baseMtime);
            HttpResponse<String> first = served.get("/page.zul");
            assertEquals(200, first.statusCode(), first::body);
            assertTrue(first.body().contains("FRESHREADMARK"), () -> "the project zk.xml was not read: " + first.body());
            long renderedAt = System.currentTimeMillis();

            writeWithMtime(zul, "<zk><button/>abc</zk>", baseMtime + 2_000);
            long gap = System.currentTimeMillis() - renderedAt;
            HttpResponse<String> edited = served.get("/page.zul");
            Assumptions.assumeTrue(gap < 5_000, "inconclusive: the edit landed " + gap + "ms later");
            assertTrue(edited.body().contains("abc"),
                    () -> "the edit was served stale, so the project's checkPeriod got through: " + edited.body());
        }
    }

    // ---- T10: one rendering check per allowed category -----------------------------------------

    /**
     * Each marker was measured with and without its setting on both variants before it was chosen
     * ({@code doc/testing-guide.md}, "2. Launcher render tests: markers"); the control render without a zk.xml re-checks that here, so a marker the setting
     * does not produce fails the test instead of passing it.
     */
    static Stream<Object[]> categoryCases() {
        List<Object[]> cases = List.of(
                new Object[]{"mold", library("org.zkoss.zul.Groupbox.mold", "3d"),
                        "<zk><groupbox><caption label=\"G\"/></groupbox></zk>", GROUPBOX_3D_MARK, true},
                new Object[]{"css.flex", library("org.zkoss.zul.css.flex", "false"),
                        // Not inside an hbox: an EE hbox renders cssflex:false on its own.
                        "<zk><div hflex=\"1\">A</div></zk>", "cssflex:false", true},
                new Object[]{"autohidePaging", library("org.zkoss.zul.grid.autohidePaging", "false"),
                        "<zk><grid mold=\"paging\" pageSize=\"10\"><rows><row>a</row><row>b</row></rows></grid></zk>",
                        "autohide:true", false},
                new Object[]{"label-location",
                        "<system-config><label-location>/WEB-INF/probe-labels.properties</label-location></system-config>",
                        "<zk><label value=\"${labels.probegreeting}\"/></zk>", "value:'LABELLOCATIONMARK'", true},
                new Object[]{"label.web.location",
                        library("org.zkoss.util.label.web.location", "/WEB-INF/probe-labels.properties"),
                        "<zk><label value=\"${labels.probegreeting}\"/></zk>", "value:'LABELLOCATIONMARK'", true},
                new Object[]{"data-handler",
                        "<client-config><data-handler><name>probe</name>"
                                + "<script>var DATAHANDLERMARK = 1;</script></data-handler></client-config>",
                        "<zk><button label=\"Hi\"/></zk>", "DATAHANDLERMARK", true});
        return Variants.both().flatMap(v -> cases.stream()
                .map(c -> new Object[]{v, c[0], c[1], c[2], c[3], c[4]}));
    }

    @ParameterizedTest(name = "T10 {1} [{0}]")
    @MethodSource("categoryCases")
    void allowedCategoryChangesTheRenderedPage(Variants.Named variant, String category, String setting, String page,
            String marker, boolean markerAppears, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path withSetting = labelledDocroot(temp.resolve("with"), page);
        Path control = labelledDocroot(temp.resolve("control"), page);
        writeZkXml(withSetting, "<zk>" + setting + "</zk>");

        String html = renderOk(res, withSetting, "/page.zul", null);
        String controlHtml = renderOk(res, control, "/page.zul", null);

        assertEquals(!markerAppears, controlHtml.contains(marker),
                () -> "the marker must depend on the setting; control render: " + controlHtml);
        assertEquals(markerAppears, html.contains(marker),
                () -> category + " was not applied: " + html);
    }

    /**
     * Not in {@link #categoryCases()}, and on the CE rows of {@link PreferredThemeTest} rather than on
     * {@link Variants}: on the EE classpaths {@code Variants} resolves, disabling ZK's own
     * {@code ~./zul/css/zk.wcs} fails the render with an {@code IndexOutOfBoundsException} from
     * zkmax's {@code TabletThemeURIHandler} (measured with {@code manual-test}'s ZK 10.1.0-jakarta, both
     * the evaluation build and not), and Jetty answers the same page with the same 500 (measured with
     * the evaluation build), so the preview is faithful there. {@code disable-theme-uri} also does not
     * apply to the {@code theme-uri} entries of the same file, so a CE core is the one place to see it work. The
     * marker was measured on these classpaths: the link is there without the setting, gone with it.
     */
    @ParameterizedTest(name = "T10 disable-theme-uri [{0}]")
    @MethodSource("org.zkoss.zkpreview.PreferredThemeTest#rows")
    void disableThemeUriRemovesAStylesheet(PreferredThemeTest.Row row, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = row.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        Path withSetting = labelledDocroot(temp.resolve("with"), "<zk><button label=\"Hi\"/></zk>");
        Path control = labelledDocroot(temp.resolve("control"), "<zk><button label=\"Hi\"/></zk>");
        writeZkXml(withSetting,
                "<zk><desktop-config><disable-theme-uri>~./zul/css/zk.wcs</disable-theme-uri></desktop-config></zk>");

        String html = renderOk(res, withSetting, "/page.zul", null);
        String controlHtml = renderOk(res, control, "/page.zul", null);

        assertTrue(controlHtml.contains("zul/css/zk.wcs\""), controlHtml);
        assertFalse(html.contains("zul/css/zk.wcs\""), html);
    }

    /**
     * Mutation-checked: with the docroot rule switched off, the javax row renders the outside label
     * and fails; the jakarta (10.1 EE) row does not read a {@code file:} label location even then,
     * so only the javax row is load-bearing here. {@code ProjectZkXmlOverlayTest} covers the rule.
     */
    @ParameterizedTest(name = "T10 a label-location outside the docroot is not read [{0}]")
    @MethodSource("variants")
    void labelLocationOutsideTheDocrootIsNotRead(Variants.Named variant, @TempDir Path temp) throws Exception {
        assertOutsideLabelNotRendered(variant, temp, "");
    }

    /** ZK reads only the element's own text, so a nested element must not disguise the path. */
    @ParameterizedTest(name = "T10 a label-location disguised by a nested element is not read [{0}]")
    @MethodSource("variants")
    void disguisedLabelLocationOutsideTheDocrootIsNotRead(Variants.Named variant, @TempDir Path temp)
            throws Exception {
        assertOutsideLabelNotRendered(variant, temp, "<x>/WEB-INF/</x>");
    }

    private static void assertOutsideLabelNotRendered(Variants.Named variant, Path temp, String prefix)
            throws Exception {
        ZkClasspathResolver.Resolution res = resolve(variant);
        Path outside = temp.resolve("outside.properties");
        write(outside, "probegreeting=OUTSIDELABELMARK\n");
        Path docroot = temp.resolve("docroot");
        writeZkXml(docroot, "<zk><system-config><label-location>" + prefix + outside.toUri()
                + "</label-location></system-config>"
                + embed("<script>var OUTSIDEREADMARK=1;</script>") + "</zk>");
        write(docroot.resolve("page.zul"), "<zk><label value=\"${labels.probegreeting}\"/></zk>");

        String html = renderOk(res, docroot, "/page.zul", null);

        assertTrue(html.contains("OUTSIDEREADMARK"), () -> "the project zk.xml was not read: " + html);
        assertFalse(html.contains("OUTSIDELABELMARK"), html);
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static ZkClasspathResolver.Resolution resolve(Variants.Named variant) {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        return res;
    }

    private static String renderOk(ZkClasspathResolver.Resolution res, Path docroot, String zul,
            ForbiddenLoadTracker tracker) throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(res.jars, docroot, tracker)) {
            RenderResult r = engine.renderZul(zul);
            assertTrue(r.isSuccess(), () -> describe(r));
            return r.getHtml();
        }
    }

    /** A production-like engine whose context answers {@code /WEB-INF/zk.xml} with {@code zkXml}. */
    private static RenderEngine engineServingWebInfZkXml(ZkClasspathResolver.Resolution res, Path docroot, URL zkXml,
            ForbiddenLoadTracker tracker) throws Exception {
        if (VariantDetector.detect(res.jars) == ZkVariant.JAKARTA) {
            return new JakartaRenderEngine(res.jars, docroot, tracker) {
                @Override
                protected MockServletContextCore createServletContext(Path webappDir) {
                    return new org.zkoss.zkpreview.jakarta.mock.MockServletContext(webappDir) {
                        @Override
                        public URL getResource(String path) throws MalformedURLException {
                            return WEB_INF_ZK_XML.equals(path) ? zkXml : super.getResource(path);
                        }
                    };
                }
            };
        }
        return new JavaxRenderEngine(res.jars, docroot, tracker) {
            @Override
            protected MockServletContextCore createServletContext(Path webappDir) {
                return new org.zkoss.zkpreview.javax.mock.MockServletContext(webappDir) {
                    @Override
                    public URL getResource(String path) throws MalformedURLException {
                        return WEB_INF_ZK_XML.equals(path) ? zkXml : super.getResource(path);
                    }
                };
            }
        };
    }

    /**
     * The variant's jars plus a classes directory holding a {@code metainfo/zk/zk.xml} with
     * {@code settings}.
     */
    private static List<File> withClasspathZkXml(ZkClasspathResolver.Resolution res, Path classes, String settings)
            throws Exception {
        write(classes.resolve(CLASSPATH_ZK_XML), probeZkXml(settings));
        return plus(res, classes);
    }

    /** As {@link #withClasspathZkXml}, with the file packaged in a jar, as a dependency ships it. */
    private static List<File> withJarredZkXml(ZkClasspathResolver.Resolution res, Path jar, String settings)
            throws Exception {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(CLASSPATH_ZK_XML));
            out.write(probeZkXml(settings).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return plus(res, jar);
    }

    /** The variant's jars, then {@code entry}, the order in which the plugin hands over the module's own roots. */
    private static List<File> plus(ZkClasspathResolver.Resolution res, Path entry) {
        List<File> classpath = new ArrayList<>(res.jars);
        classpath.add(entry.toFile());
        return classpath;
    }

    /**
     * A {@code metainfo/zk/config.xml} as the issue reported it: root {@code <config>}, no
     * {@code <depends>}, a project listener, and an {@code <embed>} carrying {@code mark}.
     */
    private static String probeConfigXml(String mark) {
        return "<config><config-name>zkpreviewprobe</config-name>"
                + "<listener><listener-class>org.zkoss.zkpreview.testcanary.ProjectListener</listener-class>"
                + "</listener>"
                + embed("<script>var " + mark + "=1;</script>")
                + "</config>";
    }

    /** ZK's own {@code xul/html} {@code lang.xml}, as a project would copy it from the zul jar. */
    private static String stockZulLangXml(ZkClasspathResolver.Resolution res) throws IOException {
        for (File jar : res.jars) {
            if (!jar.isFile()) {
                continue;
            }
            try (JarFile jarFile = new JarFile(jar)) {
                JarEntry entry = jarFile.getJarEntry(CLASSPATH_LANG_XML);
                if (entry == null) {
                    continue;
                }
                String xml = new String(jarFile.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                if (xml.contains("<language-name>xul/html</language-name>")) {
                    return xml;
                }
            }
        }
        throw new AssertionError("no xul/html lang.xml in " + res.jars);
    }

    private static String probeLangAddon(String content) {
        return "<language-addon><addon-name>zkpreviewprobe</addon-name><language-name>xul/html</language-name>"
                + content + "</language-addon>";
    }

    /** A {@code <probebox>} that extends {@code div} and sets {@link #PROBEBOX_MARK} as its sclass. */
    private static String probeboxDefinition(String extraSettings) {
        return "<component><component-name>probebox</component-name><extends>div</extends>"
                + extraSettings
                + "<property><property-name>sclass</property-name><property-value>" + PROBEBOX_MARK
                + "</property-value></property></component>";
    }

    /**
     * {@link #render}, failing with the project classes asked for when the engine does not start:
     * ZK aborts its bootstrap on a class a project file names, so a red run names that class.
     */
    private static RenderResult renderReportingAskedClasses(List<File> classpath, Path docroot,
            ForbiddenLoadTracker tracker) {
        return assertDoesNotThrow(() -> render(classpath, docroot, tracker),
                () -> "the engine did not start; project classes asked for: " + tracker.getAttempts());
    }

    /** A render's result and what the engine's start and the render wrote to {@link System#err}. */
    private record RenderWithStderr(RenderResult result, String stderr) {
    }

    /** {@link #renderReportingAskedClasses}, also capturing {@link System#err}, where the launcher's notices go. */
    private static RenderWithStderr renderCapturingStderr(List<File> classpath, Path docroot,
            ForbiddenLoadTracker tracker) {
        PrintStream original = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            RenderResult r = renderReportingAskedClasses(classpath, docroot, tracker);
            return new RenderWithStderr(r, captured.toString(StandardCharsets.UTF_8));
        } finally {
            System.setErr(original);
        }
    }

    /** A {@code [zk-preview]} notice about the {@code lang.xml} in {@code classes} that mentions {@code reason}. */
    private static void assertLangXmlNotice(String stderr, Path classes, String reason) throws Exception {
        String notice = "[zk-preview] " + classes.resolve(CLASSPATH_LANG_XML).toUri().toURL();
        assertTrue(stderr.lines().anyMatch(line -> line.startsWith(notice) && line.contains(reason)),
                () -> "expected a notice starting with " + notice + " about " + reason + ", stderr: " + stderr);
    }

    private static void assertNoLangXmlNotice(String stderr, Path classes) throws Exception {
        String notice = "[zk-preview] " + classes.resolve(CLASSPATH_LANG_XML).toUri().toURL();
        assertFalse(stderr.contains(notice), () -> "the launcher must not drop the file, stderr: " + stderr);
    }

    /** A {@code lang.xml} for {@link #PROBE_LANGUAGE}, without a renderer unless {@code content} has one. */
    private static String probeLangXml(String content) {
        return "<language><language-name>" + PROBE_LANGUAGE + "</language-name><device-type>ajax</device-type>"
                + "<namespace>" + PROBE_LANGUAGE_NAMESPACE + "</namespace><extension>zkpreviewprobe</extension>"
                + content + "</language>";
    }

    /**
     * A {@code <probebox>} for the probe language, which has no {@code div} to extend: ZK's own
     * {@code Div} with {@link #PROBEBOX_MARK} as its sclass.
     */
    private static String probeLanguageBoxDefinition() {
        return "<component><component-name>probebox</component-name>"
                + "<component-class>org.zkoss.zul.Div</component-class><widget-class>zul.wgt.Div</widget-class>"
                + "<mold><mold-name>default</mold-name><mold-uri>mold/div.js</mold-uri></mold>"
                + "<property><property-name>sclass</property-name><property-value>" + PROBEBOX_MARK
                + "</property-value></property></component>";
    }

    /** A {@code <probelabel>} for the probe language: ZK's own {@code Label}. */
    private static String probeLanguageLabelDefinition() {
        return "<component><component-name>probelabel</component-name>"
                + "<component-class>org.zkoss.zul.Label</component-class><widget-class>zul.wgt.Label</widget-class>"
                + "<mold><mold-name>default</mold-name><mold-uri>mold/label.js</mold-uri></mold></component>";
    }

    /** A label template that names {@code <probelabel>}, followed by {@code attribute}. */
    private static String probeLabelTemplate(String attribute) {
        return "<label-template><component-name>probelabel</component-name>" + attribute + "</label-template>";
    }

    /** A logback configuration whose root logger writes to a canary appender named {@code appenderClass}. */
    private static String logbackConfiguration(String appenderClass) {
        return "<configuration><appender name=\"PROBE\" class=\"org.zkoss.zkpreview.testcanary." + appenderClass
                + "\"/><root level=\"INFO\"><appender-ref ref=\"PROBE\"/></root></configuration>";
    }

    /**
     * A log4j2 plugin cache, in the format {@code PluginCache.loadCacheFiles} reads, holding one
     * {@code Lookup} plugin of {@code pluginClass}.
     */
    private static byte[] log4j2PluginCache(String pluginClass) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(1);
            out.writeUTF("lookup");
            out.writeInt(1);
            out.writeUTF("zkpreviewprobe");
            out.writeUTF(pluginClass);
            out.writeUTF("zkpreviewprobe");
            out.writeBoolean(false);
            out.writeBoolean(false);
        }
        return bytes.toByteArray();
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static RenderResult render(List<File> classpath, Path docroot, ForbiddenLoadTracker tracker)
            throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker)) {
            return engine.renderZul("/page.zul");
        }
    }

    private static void assertNoProjectClassLoaded(ForbiddenLoadTracker tracker) {
        assertEquals(List.of(), tracker.getAttempts(), "no project class may be loaded");
    }

    private static void assertRendered(RenderResult r, String marker, String problem) {
        assertTrue(r.isSuccess(), () -> describe(r));
        assertTrue(r.getHtml().contains(marker), () -> problem + ": " + r.getHtml());
    }

    /**
     * ZK orders classpath {@code zk.xml} files by {@code <depends>}, and theme setup needs this one
     * to come after {@code zul} ({@code doc/testing-guide.md}, "2. Launcher render tests: markers").
     */
    private static String probeZkXml(String settings) {
        return "<zk><config-name>zkpreviewprobe</config-name><depends>zul</depends>" + settings + "</zk>";
    }

    private static String describe(RenderResult r) {
        return r.isSuccess() ? "success" : "expected SUCCESS, got: " + r.getError().getMessage();
    }

    private static Path labelledDocroot(Path docroot, String page) throws Exception {
        write(docroot.resolve("page.zul"), page);
        write(docroot.resolve("WEB-INF/probe-labels.properties"), "probegreeting=LABELLOCATIONMARK\n");
        return docroot;
    }

    private static String library(String name, String value) {
        return "<library-property><name>" + name + "</name><value>" + value + "</value></library-property>";
    }

    private static String embed(String content) {
        return "<device-config><device-type>ajax</device-type><embed><![CDATA[" + content + "]]></embed>"
                + "</device-config>";
    }

    private static void restoreSystemProperty(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private static void writeZkXml(Path docroot, String content) throws Exception {
        write(docroot.resolve("WEB-INF/zk.xml"), content);
    }

    private static void write(Path file, String content) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static void write(Path file, byte[] content) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    private static void writeWithMtime(Path file, String content, long mtimeMillis) throws Exception {
        write(file, content);
        Files.setLastModifiedTime(file, FileTime.fromMillis(mtimeMillis));
    }

    /** An engine behind a real {@link PreviewHttpServer}, docroot route included. */
    private static final class Served implements AutoCloseable {
        final RenderEngine engine;
        final PreviewHttpServer server;

        private Served(RenderEngine engine, PreviewHttpServer server) {
            this.engine = engine;
            this.server = server;
        }

        static Served start(ZkClasspathResolver.Resolution res, Path docroot) throws Exception {
            return start(res, docroot, null);
        }

        static Served start(ZkClasspathResolver.Resolution res, Path docroot, ForbiddenLoadTracker tracker)
                throws Exception {
            return start(res.jars, docroot, tracker);
        }

        static Served start(List<File> classpath, Path docroot, ForbiddenLoadTracker tracker) throws Exception {
            RenderEngine engine = RenderEngineFactory.create(classpath, docroot, tracker);
            PreviewHttpServer server = new PreviewHttpServer(engine, 0, null, docroot);
            server.start();
            return new Served(engine, server);
        }

        HttpResponse<String> get(String path) throws Exception {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            return client.send(HttpRequest.newBuilder()
                            .uri(URI.create("http://127.0.0.1:" + server.getPort() + path))
                            .timeout(Duration.ofSeconds(60)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws Exception {
            server.stop();
            engine.close();
        }
    }
}
