package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * T3 (#81): {@code org.zkoss.theme.preferred} in the project's {@code WEB-INF/zk.xml} switches the
 * previewed theme, given the theme jar is on the classpath (the plugin hands the launcher every
 * module library, plan F7).
 *
 * <p>Like {@code AddonMatrix}, each row resolves its own pom: the ZK core plus the {@code sapphire}
 * theme jar, with the theme's transitive ZK dependencies excluded, because its pom drags in an
 * older, javax, EE ZK. The marker {@code zk.themeName='sapphire'} was measured: the same page
 * renders {@code zk.themeName='iceblue'} without the setting, on both rows.
 */
class PreferredThemeTest {

    private static final String SAPPHIRE_MARKER = "zk.themeName='sapphire'";
    private static final String DEFAULT_MARKER = "zk.themeName='iceblue'";

    private static final Map<String, ZkClasspathResolver.Resolution> RESOLVED = new ConcurrentHashMap<>();

    record Row(String label, String zkVersion, String sapphireVersion, String servletApi) {
        ZkClasspathResolver.Resolution resolve() {
            return RESOLVED.computeIfAbsent(label, k -> ZkClasspathResolver.resolve(pom()));
        }

        String pom() {
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
                    + "  <modelVersion>4.0.0</modelVersion>\n"
                    + "  <groupId>org.zkoss.zkpreview</groupId>\n"
                    + "  <artifactId>preferred-theme-probe</artifactId>\n"
                    + "  <version>1.0-SNAPSHOT</version>\n"
                    + "  <packaging>pom</packaging>\n"
                    + "  <dependencies>\n"
                    + "    <dependency><groupId>org.zkoss.zk</groupId><artifactId>zkbind</artifactId>"
                    + "<version>" + zkVersion + "</version></dependency>\n"
                    + "    <dependency><groupId>org.zkoss.theme</groupId><artifactId>sapphire</artifactId>"
                    + "<version>" + sapphireVersion + "</version>\n"
                    + "      <exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion>"
                    + "</exclusions></dependency>\n"
                    + servletApi
                    + "  </dependencies>\n"
                    + "  <repositories>\n"
                    + "    <repository><id>ZK CE</id><url>https://mavensync.zkoss.org/maven2</url></repository>\n"
                    + "    <repository><id>ZK EE</id><url>https://maven.zkoss.org/repo/zk/ee</url></repository>\n"
                    + "    <repository><id>ZK EE Eval</id><url>https://mavensync.zkoss.org/zk/ee-eval</url>"
                    + "</repository>\n"
                    + "  </repositories>\n"
                    + "</project>\n";
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static Stream<Row> rows() {
        return Stream.of(
                new Row("zk9.6.0.2-javax+sapphire9.6.0", "9.6.0.2", "9.6.0",
                        "    <dependency><groupId>javax.servlet</groupId><artifactId>javax.servlet-api</artifactId>"
                                + "<version>4.0.1</version><scope>provided</scope></dependency>\n"),
                new Row("zk10.1.0-jakarta+sapphire10.0.1", "10.1.0-jakarta", "10.0.1",
                        "    <dependency><groupId>jakarta.servlet</groupId><artifactId>jakarta.servlet-api</artifactId>"
                                + "<version>5.0.0</version><scope>provided</scope></dependency>\n"));
    }

    @ParameterizedTest(name = "T3 preferred theme from zk.xml [{0}]")
    @MethodSource("rows")
    void preferredThemeFromZkXmlIsUsed(Row row, @TempDir Path temp) throws Exception {
        ZkClasspathResolver.Resolution res = row.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        Path withSetting = docroot(temp.resolve("with"));
        Path control = docroot(temp.resolve("control"));
        Files.writeString(withSetting.resolve("WEB-INF/zk.xml"), "<zk><library-property>"
                + "<name>org.zkoss.theme.preferred</name><value>sapphire</value></library-property></zk>",
                StandardCharsets.UTF_8);

        String html = render(res, withSetting);
        String controlHtml = render(res, control);

        assertTrue(controlHtml.contains(DEFAULT_MARKER), () -> "control must render the default theme: " + controlHtml);
        assertTrue(html.contains(SAPPHIRE_MARKER), () -> "the preferred theme was not applied: " + html);
    }

    private static Path docroot(Path dir) throws Exception {
        Files.createDirectories(dir.resolve("WEB-INF"));
        Files.writeString(dir.resolve("page.zul"), "<zk><button label=\"Hi\"/></zk>", StandardCharsets.UTF_8);
        return dir;
    }

    private static String render(ZkClasspathResolver.Resolution res, Path docroot) throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(res.jars, docroot)) {
            RenderResult r = engine.renderZul("/page.zul");
            assertTrue(r.isSuccess(), () -> r.isSuccess() ? "" : r.getError().getMessage());
            return r.getHtml();
        }
    }
}
