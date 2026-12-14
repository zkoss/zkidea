package org.zkoss.zkpreview.mockcore;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Builds the copy of a project's classpath {@code metainfo/zk/lang.xml} that ZK reads in the
 * preview (#143): what defines the language, its components and its templates, so pages that use
 * them still render, with ZK's stock classes in place of the project's. Pure: no I/O, so
 * {@link ClasspathZkXml} owns reading and writing.
 *
 * <p>While ZK loads a language ({@code DefinitionLoaders.parseLang}) it creates the
 * {@code <renderer-class>} and each {@code <message-loader-class>}, initialises a
 * {@code <version>}'s {@code version-class}, loads the macro, native and shadow template classes
 * and applies {@code <system-property>} to the whole JVM. A language needs a renderer, and a
 * {@code <macro-uri>} component needs the macro template while ZK loads it, so the copy names the
 * classes ZK's own languages name: {@code org.zkoss.zul.impl.PageRenderer} (zul jar) and the
 * template classes in {@link #STOCK_TEMPLATES} (zk jar). A {@code <version>} keeps only its
 * {@code <zk-version>}, so ZK still skips a language that needs a newer ZK
 * ({@code ConfigParser.checkVersion}). The rest is kept as {@link ProjectLangAddonOverlay} keeps it
 * in an add-on, through the same code: a language definition and an add-on share ZK's parser.
 *
 * <p>ZK rethrows any failure of a {@code lang.xml}, which stops the whole launcher, where it only
 * logs a failed add-on. So a file without a non-empty {@code <language-name>}, {@code <device-type>},
 * {@code <namespace>} or {@code <renderer-class>}, or without an {@code <extension>} that ZK
 * accepts, is dropped as a whole, like one that does not parse, and a {@code <label-template>}
 * without a non-empty {@code <component-name>} and {@code <component-attribute>} is left out.
 */
final class ProjectLangXmlOverlay {

    private static final String STOCK_RENDERER = "org.zkoss.zul.impl.PageRenderer";

    private static final String ROOT = "language";
    private static final String RENDERER_CLASS = "renderer-class";
    private static final String EXTENSION = "extension";
    private static final String LABEL_TEMPLATE = "label-template";
    private static final String VERSION = "version";
    private static final String ZK_VERSION = "zk-version";

    /** {@code LanguageDefinition}'s label template refuses an empty one of these. */
    private static final List<String> LABEL_TEMPLATE_REQUIRED = List.of("component-name", "component-attribute");

    private static final List<String> REQUIRED_ELEMENTS =
            List.of("language-name", "device-type", "namespace", RENDERER_CLASS);

    /** {@code DefinitionLoaders.parseExtensions} refuses any other character. */
    private static final Pattern ACCEPTED_EXTENSION = Pattern.compile("[A-Za-z0-9]+");

    /**
     * Top-level elements the preview keeps, each with its whole subtree: the language's identity and
     * the two flags that name no class, and what {@link ProjectLangAddonOverlay#KEPT_ELEMENTS} keeps
     * of an add-on's body.
     */
    private static final Set<String> KEPT_ELEMENTS = Set.of("language-name", "device-type", "namespace", EXTENSION,
            "case-insensitive", "native-namespace", "depends", "component", "component-extends-language",
            "javascript", "javascript-module", "stylesheet", "zscript");

    /** A template ZK reads from a language: its element, the child that names its class, and ZK's own class. */
    private record StockTemplate(String element, String classElement, String stockClass) {
    }

    /** The classes ZK's zul and zhtml languages name, in the zk jar of every release the launcher supports. */
    private static final List<StockTemplate> STOCK_TEMPLATES = List.of(
            new StockTemplate("macro-template", "macro-class", "org.zkoss.zk.ui.HtmlMacroComponent"),
            new StockTemplate("native-template", "native-class", "org.zkoss.zk.ui.HtmlNativeComponent"),
            new StockTemplate("shadow-template", "shadow-class", "org.zkoss.zk.ui.HtmlShadowElement"));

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
        appendLabelTemplate(projectRoot, out, problems);
        appendStockTemplates(projectRoot, out);
        appendZkVersionRequirement(projectRoot, out);
        out.getDocumentElement().appendChild(textElement(out, RENDERER_CLASS, STOCK_RENDERER));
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

    /** ZK reads only the first label template, and stops on one without either required value. */
    private static void appendLabelTemplate(Element projectRoot, Document out, ProjectZkXmlOverlay.Problems problems) {
        Optional<Element> template = firstChild(projectRoot, LABEL_TEMPLATE);
        if (template.isEmpty()) {
            return;
        }
        if (hasRequiredLabelValues(template.get())) {
            out.getDocumentElement().appendChild(ProjectZkXmlOverlay.copy(template.get(), out, any -> true));
        } else {
            problems.add(" has a <label-template> without a <component-name> or <component-attribute>,"
                    + " which ZK requires, so the preview ignores that template");
        }
    }

    private static boolean hasRequiredLabelValues(Element template) {
        return LABEL_TEMPLATE_REQUIRED.stream().allMatch(required -> ProjectZkXmlOverlay.hasText(template, required));
    }

    /** Each template the project defines, naming ZK's own class instead of the project's. */
    private static void appendStockTemplates(Element projectRoot, Document out) {
        for (StockTemplate template : STOCK_TEMPLATES) {
            if (firstChild(projectRoot, template.element()).isPresent()) {
                Element stock = out.createElementNS(null, template.element());
                stock.appendChild(textElement(out, template.classElement(), template.stockClass()));
                out.getDocumentElement().appendChild(stock);
            }
        }
    }

    /** The {@code <zk-version>} of the first {@code <version>}, which is the one ZK checks, without its class. */
    private static void appendZkVersionRequirement(Element projectRoot, Document out) {
        firstChild(projectRoot, VERSION).flatMap(project -> firstChild(project, ZK_VERSION)).ifPresent(required -> {
            Element requirement = out.createElementNS(null, VERSION);
            requirement.appendChild(textElement(out, ZK_VERSION, ProjectZkXmlOverlay.text(required)));
            out.getDocumentElement().appendChild(requirement);
        });
    }

    /** ZK's idom {@code getElement}: the first child of that name. */
    private static Optional<Element> firstChild(Element parent, String localName) {
        return ProjectZkXmlOverlay.children(parent, localName).stream().findFirst();
    }

    private static Element textElement(Document out, String name, String text) {
        Element element = out.createElementNS(null, name);
        element.setTextContent(text);
        return element;
    }
}
