package org.zkoss.zkpreview.mockcore;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Builds the copy of a project's classpath {@code metainfo/zk/lang.xml} that ZK reads in the
 * preview (#143): what defines the language and its components, so pages that use them still
 * render, with ZK's stock page renderer in place of the project's. Pure: no I/O, so
 * {@link ClasspathZkXml} owns reading and writing.
 *
 * <p>While ZK loads a language ({@code DefinitionLoaders.parseLang}) it creates the
 * {@code <renderer-class>} and each {@code <message-loader-class>}, initialises a
 * {@code <version>}'s {@code version-class}, loads the template classes and applies
 * {@code <system-property>} to the whole JVM. A language needs a renderer, so the copy names
 * {@code org.zkoss.zul.impl.PageRenderer}, which every zul jar has. The rest is kept as
 * {@link ProjectLangAddonOverlay} keeps it in an add-on, through the same code: a language
 * definition and an add-on share ZK's parser.
 *
 * <p>ZK rethrows any failure of a {@code lang.xml}, which stops the whole launcher, where it only
 * logs a failed add-on. So a file without a non-empty {@code <language-name>}, {@code <device-type>},
 * {@code <namespace>} or {@code <renderer-class>}, or without an {@code <extension>} that ZK
 * accepts, is dropped as a whole, like one that does not parse.
 */
final class ProjectLangXmlOverlay {

    private static final String STOCK_RENDERER = "org.zkoss.zul.impl.PageRenderer";

    private static final String ROOT = "language";
    private static final String RENDERER_CLASS = "renderer-class";
    private static final String EXTENSION = "extension";

    private static final List<String> REQUIRED_ELEMENTS =
            List.of("language-name", "device-type", "namespace", RENDERER_CLASS);

    /** {@code DefinitionLoaders.parseExtensions} refuses any other character. */
    private static final Pattern ACCEPTED_EXTENSION = Pattern.compile("[A-Za-z0-9]+");

    /**
     * Top-level elements the preview keeps, each with its whole subtree: the language's identity,
     * and what {@link ProjectLangAddonOverlay#KEPT_ELEMENTS} keeps of an add-on's body.
     */
    private static final Set<String> KEPT_ELEMENTS = Set.of("language-name", "device-type", "namespace", EXTENSION,
            "depends", "component", "component-extends-language", "javascript", "javascript-module", "stylesheet",
            "zscript");

    private ProjectLangXmlOverlay() {
    }

    /** The kept part of {@code projectXml}, named {@code source} in warnings, with the stock renderer. */
    static ProjectZkXmlOverlay.FilteredClasspathFile filter(String source, byte[] projectXml) {
        ProjectZkXmlOverlay.Problems problems = new ProjectZkXmlOverlay.Problems(source);
        Optional<Document> project = ProjectZkXmlOverlay.parseProject(projectXml, problems);
        if (project.isEmpty()) {
            return new ProjectZkXmlOverlay.FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Element projectRoot = project.get().getDocumentElement();
        Optional<String> refusal = whyZkRefuses(projectRoot);
        if (refusal.isPresent()) {
            problems.add(refusal.get() + ", which ZK refuses in a lang.xml, so the preview ignores it");
            return new ProjectZkXmlOverlay.FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Document out = ProjectZkXmlOverlay.newDocument(ROOT);
        ProjectLangAddonOverlay.appendKeptElements(projectRoot, out, problems, KEPT_ELEMENTS);
        out.getDocumentElement().appendChild(stockRenderer(out));
        return new ProjectZkXmlOverlay.FilteredClasspathFile(
                Optional.of(ProjectZkXmlOverlay.serialize(out)), problems.summary());
    }

    /** Why ZK would refuse the whole language, continuing a sentence that starts with the file's name. */
    private static Optional<String> whyZkRefuses(Element projectRoot) {
        for (String required : REQUIRED_ELEMENTS) {
            if (!ProjectZkXmlOverlay.hasText(projectRoot, required)) {
                return Optional.of(" has no <" + required + ">");
            }
        }
        if (!hasOnlyAcceptedExtensions(projectRoot)) {
            return Optional.of(" has no <extension>, or one that is not only letters and digits");
        }
        return Optional.empty();
    }

    /** At least one non-empty extension, and no other kind; ZK skips empty ones. */
    private static boolean hasOnlyAcceptedExtensions(Element projectRoot) {
        List<String> extensions = ProjectZkXmlOverlay.children(projectRoot, EXTENSION).stream()
                .map(ProjectZkXmlOverlay::text)
                .filter(ext -> !ext.isEmpty())
                .toList();
        return !extensions.isEmpty() && extensions.stream().allMatch(ext -> ACCEPTED_EXTENSION.matcher(ext).matches());
    }

    private static Element stockRenderer(Document out) {
        Element renderer = out.createElementNS(null, RENDERER_CLASS);
        renderer.setTextContent(STOCK_RENDERER);
        return renderer;
    }
}
