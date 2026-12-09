package org.zkoss.zkpreview.mockcore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #81: the project's {@code WEB-INF/zk.xml} is read the way ZK's own parser reads it, as bytes whose
 * encoding the file itself declares (or marks with a byte order mark), not as UTF-8 text; and the
 * isolation hooks ZK reads next come from the launcher, whatever the docroot holds.
 */
class MockServletContextZkXmlTest {

    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final String THEME_URI = "/css/café.css";

    @TempDir
    Path docroot;

    @Test
    void aUtf8FileWithAByteOrderMarkIsApplied() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(UTF8_BOM);
        bytes.write(zkXml("UTF-8").getBytes(StandardCharsets.UTF_8));
        writeProjectZkXml(bytes.toByteArray());

        assertThemeUriApplied(new MockServletContextCore(docroot));
    }

    @Test
    void anIso88591FileWithNonAsciiTextIsApplied() throws Exception {
        writeProjectZkXml(zkXml("ISO-8859-1").getBytes(StandardCharsets.ISO_8859_1));

        assertThemeUriApplied(new MockServletContextCore(docroot));
    }

    /** ZK reads the hooks through this path, so a docroot file of the same name must not replace them. */
    @Test
    void theHooksPathServesTheBundledHooksEvenWhenTheDocrootHasThatFile() throws Exception {
        Path shadowing = docroot.resolve(MockServletContextCore.ISOLATION_HOOKS_PATH.substring(1));
        Files.createDirectories(shadowing.getParent());
        Files.writeString(shadowing, "<zk/>", StandardCharsets.UTF_8);

        MockServletContextCore context = new MockServletContextCore(docroot);
        String served = read(context.getResourceAsStream(MockServletContextCore.ISOLATION_HOOKS_PATH),
                StandardCharsets.UTF_8);

        assertTrue(served.contains("PreviewUiFactory"), served);
    }

    private static String zkXml(String encoding) {
        return "<?xml version=\"1.0\" encoding=\"" + encoding + "\"?>\n"
                + "<zk><desktop-config><theme-uri>" + THEME_URI + "</theme-uri></desktop-config></zk>";
    }

    private void writeProjectZkXml(byte[] content) throws Exception {
        Path file = docroot.resolve("WEB-INF/zk.xml");
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    /** What ZK reads for {@code /WEB-INF/zk.xml} must carry the theme-uri, and nothing was reported. */
    private static void assertThemeUriApplied(MockServletContextCore context) throws Exception {
        assertTrue(context.configWarning().isEmpty(), () -> "unexpected warning: " + context.configWarning());
        String served = read(context.getResourceAsStream("/WEB-INF/zk.xml"), StandardCharsets.UTF_8);
        assertTrue(served.contains("<theme-uri>" + THEME_URI + "</theme-uri>"), served);
    }

    private static String read(InputStream in, Charset charset) throws Exception {
        try (in) {
            return new String(in.readAllBytes(), charset);
        }
    }
}
