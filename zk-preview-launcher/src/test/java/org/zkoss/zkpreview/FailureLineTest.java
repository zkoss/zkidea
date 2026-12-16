package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FR-31 (#155): a render that fails while ZK creates a component names the ZUL file and line of
 * the element being created. ZK's own messages for these failures ("Not unique in ID space",
 * "Page not found") carry no position, so before #155 {@link RenderError#getLine()} was null and
 * the reader had to search the page for the element.
 *
 * <p>The line is the one ZK's SAX parser reports: the line of the start tag's closing {@code >}.
 */
class FailureLineTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");

    /** Exact releases, ZK 11 included: the line comes from ZK's parser, whose handling of plain
     * attributes and of {@code ZKLOC} this relies on. */
    static Stream<Variants.Named> variants() {
        return Variants.pinnedReleases();
    }

    @ParameterizedTest(name = "a duplicate id names the second element's line [{0}]")
    @MethodSource("variants")
    void duplicateIdNamesTheSecondElement(Variants.Named variant) throws Exception {
        RenderError error = failureOf(variant, "/failure-line/duplicate-id.zul");
        assertTrue(error.getMessage().contains("Not unique"), error::getMessage);
        assertEquals("/failure-line/duplicate-id.zul", error.getZulFile());
        assertEquals(Integer.valueOf(6), error.getLine(), error::toJson);
    }

    @ParameterizedTest(name = "a start tag over several lines is reported at its closing '>' [{0}]")
    @MethodSource("variants")
    void multiLineStartTagIsReportedAtItsClosingBracket(Variants.Named variant) throws Exception {
        RenderError error = failureOf(variant, "/failure-line/multiline-tag.zul");
        assertEquals(Integer.valueOf(8), error.getLine(), error::toJson);
    }

    @ParameterizedTest(name = "an annotated element names its line [{0}]")
    @MethodSource("variants")
    void annotatedElementNamesItsLine(Variants.Named variant) throws Exception {
        RenderError error = failureOf(variant, "/failure-line/annotated-duplicate-id.zul");
        assertEquals(Integer.valueOf(6), error.getLine(), error::toJson);
    }

    @ParameterizedTest(name = "a failure inside an included page names that page [{0}]")
    @MethodSource("variants")
    void failureInsideAnIncludedPageNamesThatPage(Variants.Named variant) throws Exception {
        RenderError error = failureOf(variant, "/failure-line/include-duplicate-id.zul");
        assertEquals("/failure-line/duplicate-id-fragment.zul", error.getZulFile(), error::toJson);
        assertEquals(Integer.valueOf(5), error.getLine(), error::toJson);
    }

    @ParameterizedTest(name = "a missing include target names the <include> [{0}]")
    @MethodSource("variants")
    void missingIncludeTargetNamesTheInclude(Variants.Named variant) throws Exception {
        RenderError error = failureOf(variant, "/include-missing.zul");
        assertEquals("/include-missing.zul", error.getZulFile());
        assertEquals(Integer.valueOf(6), error.getLine(), error::toJson);
    }

    @ParameterizedTest(name = "a failure after every element exists names no line [{0}]")
    @MethodSource("variants")
    void failureAfterEveryElementExistsNamesNoLine(Variants.Named variant) throws Exception {
        // The process-wide switch runs the controllers with no isolated retry, so the render's own
        // error comes back instead of a retried page.
        System.setProperty(IsolationMode.SYSTEM_PROPERTY, "false");
        try {
            RenderError error = failureOf(variant, "/failure-line/getter-throws.zul");
            assertTrue(error.getMessage().contains("getter failure"), error::getMessage);
            assertNull(error.getLine(), () -> "the last created <label> is not the culprit: " + error.toJson());
        } finally {
            System.clearProperty(IsolationMode.SYSTEM_PROPERTY);
        }
    }

    private static RenderError failureOf(Variants.Named variant, String zulPath) throws Exception {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        try (RenderEngine engine = RenderEngineFactory.create(res.jars, FIXTURES, null)) {
            RenderResult r = engine.renderZul(zulPath);
            assertFalse(r.isSuccess(), () -> zulPath + " must fail to render");
            assertNotNull(r.getError(), () -> zulPath + " must fail with an error: " + r.toJson());
            return r.getError();
        }
    }
}
