package org.zkoss.zkpreview.mockcore;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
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
 * template classes in {@link #STOCK_TEMPLATES} (zk jar). A project class is kept only when it is
 * exactly a class ZK's own {@code lang.xml} files name ({@link #ZK_RENDERERS},
 * {@link #ZK_MESSAGE_LOADERS}, {@link StockTemplate#zkClasses}): a project that copies one of
 * ZK's languages replaces it, since ZK keeps the later loaded language of a name and the plugin
 * puts project directories last, so the copy must keep that language's renderer, message loader and
 * templates. A {@code <version>} keeps only its
 * {@code <zk-version>}, so ZK still skips a language that needs a newer ZK
 * ({@code ConfigParser.checkVersion}). The rest is kept as {@link ProjectLangAddonOverlay} keeps it
 * in an add-on, through the same code: a language definition and an add-on share ZK's parser.
 *
 * <p>ZK rethrows any failure of a {@code lang.xml}, which stops the whole launcher, where it only
 * logs a failed add-on. So a file without a non-empty {@code <language-name>}, {@code <device-type>},
 * {@code <namespace>} or {@code <renderer-class>}, without an {@code <extension>} that ZK accepts,
 * or for a device type ZK's own jars do not define ({@link #ZK_DEVICE_TYPES}), is dropped as a
 * whole, like one that does not parse. Of the {@link #SINGLE_ELEMENTS}, which ZK reads only the
 * first of, one ZK would refuse is left out.
 */
final class ProjectLangXmlOverlay {

    private static final String STOCK_RENDERER = "org.zkoss.zul.impl.PageRenderer";

    /** The renderers ZK's zul, zhtml and zml languages name. */
    private static final Set<String> ZK_RENDERERS =
            Set.of(STOCK_RENDERER, "org.zkoss.zhtml.impl.PageRenderer", "org.zkoss.zml.impl.PageRenderer");

    /** The message loader ZK's zul language names. */
    private static final Set<String> ZK_MESSAGE_LOADERS = Set.of("org.zkoss.zul.impl.ZulMessageLoader");

    private static final String ROOT = "language";
    private static final String RENDERER_CLASS = "renderer-class";
    private static final String MESSAGE_LOADER_CLASS = "message-loader-class";
    private static final String EXTENSION = "extension";
    private static final String LABEL_TEMPLATE = "label-template";
    private static final String DYNAMIC_TAG = "dynamic-tag";
    private static final String COMPONENT_NAME = "component-name";
    private static final String DEVICE_TYPE = "device-type";
    private static final String VERSION = "version";
    private static final String ZK_VERSION = "zk-version";

    /** {@code LanguageDefinition}'s label template refuses an empty one of these. */
    private static final List<String> LABEL_TEMPLATE_REQUIRED = List.of(COMPONENT_NAME, "component-attribute");

    private static final List<String> REQUIRED_ELEMENTS =
            List.of("language-name", DEVICE_TYPE, "namespace", RENDERER_CLASS);

    /**
     * The device types ZK's own jars define, each with its {@code <device-class>} in
     * {@code metainfo/zk/config.xml}: {@code ajax} in the zk jar and {@code xml} in the zml jar
     * (checked in the zk and zkcml 8.0.5, 9.6.6 and 10.1.0 sources; in the jars, {@code ajax} for each
     * of those releases and {@code xml} for 10.1.0 only). Any other type needs a
     * {@code <device-class>} that the preview may not have created, and ZK stops on a language for a
     * device it lacks ({@code DeviceNotFoundException}).
     */
    private static final Set<String> ZK_DEVICE_TYPES = Set.of("ajax", "xml");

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

    /**
     * An element ZK reads only the first of ({@code getElement}), with what ZK requires of it and how
     * a notice names that requirement.
     */
    private record SingleElement(String name, Predicate<Element> zkAccepts, String requirement) {
    }

    /**
     * Elements that name no class. ZK's {@code IDOMs.getRequiredElementValue} refuses a dynamic tag
     * without a {@code <component-name>}, but not an empty one.
     */
    private static final List<SingleElement> SINGLE_ELEMENTS = List.of(
            new SingleElement(LABEL_TEMPLATE, ProjectLangXmlOverlay::hasRequiredLabelValues,
                    "a <component-name> or <component-attribute>"),
            new SingleElement(DYNAMIC_TAG, tag -> firstChild(tag, COMPONENT_NAME).isPresent(), "a <component-name>"));

    /**
     * A template ZK reads from a language: its element, the child that names its class, the class
     * the preview names when the project's is not one of {@code zkClasses}, and the classes ZK's own
     * languages name.
     */
    private record StockTemplate(String element, String classElement, String stockClass, Set<String> zkClasses) {
    }

    /**
     * The classes ZK's zul, zhtml and zml languages name: the Html* ones in the zk jar of every
     * release the launcher supports, the Xml* ones in the zml jar.
     */
    private static final List<StockTemplate> STOCK_TEMPLATES = List.of(
            new StockTemplate("macro-template", "macro-class", "org.zkoss.zk.ui.HtmlMacroComponent",
                    Set.of("org.zkoss.zk.ui.HtmlMacroComponent", "org.zkoss.zml.XmlMacroComponent")),
            new StockTemplate("native-template", "native-class", "org.zkoss.zk.ui.HtmlNativeComponent",
                    Set.of("org.zkoss.zk.ui.HtmlNativeComponent", "org.zkoss.zml.XmlNativeComponent")),
            new StockTemplate("shadow-template", "shadow-class", "org.zkoss.zk.ui.HtmlShadowElement",
                    Set.of("org.zkoss.zk.ui.HtmlShadowElement")));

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
            problems.add(refusal.get() + ", so the preview ignores it");
            return new ProjectZkXmlOverlay.FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Document out = ProjectZkXmlOverlay.newDocument(ROOT);
        ProjectLangAddonOverlay.appendKeptElements(projectRoot, out, problems, KEPT_ELEMENTS);
        SINGLE_ELEMENTS.forEach(single -> appendFirstIfZkAccepts(projectRoot, out, problems, single));
        appendStockTemplates(projectRoot, out);
        appendZkVersionRequirement(projectRoot, out);
        appendRenderer(projectRoot, out);
        appendZkMessageLoaders(projectRoot, out);
        return new ProjectZkXmlOverlay.FilteredClasspathFile(
                Optional.of(ProjectZkXmlOverlay.serialize(out)), problems.summary());
    }

    /**
     * Why ZK would refuse the whole language in the preview, continuing a sentence that starts with
     * the file's name.
     */
    private static Optional<String> whyZkRefuses(Element projectRoot) {
        for (String required : REQUIRED_ELEMENTS) {
            if (!ProjectZkXmlOverlay.hasText(projectRoot, required)) {
                return Optional.of(" has no <" + required + ">, which ZK refuses in a lang.xml");
            }
        }
        if (!hasOnlyAcceptedExtensions(projectRoot)) {
            return Optional.of(" has no <extension>, or one that is not only letters and digits,"
                    + " which ZK refuses in a lang.xml");
        }
        // Present: the REQUIRED_ELEMENTS check above has returned unless the first <device-type> has text.
        String deviceType = ProjectZkXmlOverlay.text(firstChild(projectRoot, DEVICE_TYPE).orElseThrow());
        if (!ZK_DEVICE_TYPES.contains(deviceType)) {
            return Optional.of(" is for the device type " + deviceType + ", which ZK does not define;"
                    + " the preview does not create a project <device-class>");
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

    /** The first {@code single} element of {@code projectRoot}, left out with a notice if ZK would stop on it. */
    private static void appendFirstIfZkAccepts(Element projectRoot, Document out,
            ProjectZkXmlOverlay.Problems problems, SingleElement single) {
        Optional<Element> first = firstChild(projectRoot, single.name());
        if (first.isEmpty()) {
            return;
        }
        if (single.zkAccepts().test(first.get())) {
            out.getDocumentElement().appendChild(ProjectZkXmlOverlay.copy(first.get(), out, any -> true));
        } else {
            problems.add(" has a <" + single.name() + "> without " + single.requirement()
                    + ", which ZK requires, so the preview ignores it");
        }
    }

    private static boolean hasRequiredLabelValues(Element template) {
        return LABEL_TEMPLATE_REQUIRED.stream().allMatch(required -> ProjectZkXmlOverlay.hasText(template, required));
    }

    /**
     * The project's renderer if it is one ZK's own languages name, else the stock one. A project
     * that copies one of ZK's languages replaces it, so it must keep that language's renderer.
     */
    private static void appendRenderer(Element projectRoot, Document out) {
        String renderer = ProjectZkXmlOverlay.text(firstChild(projectRoot, RENDERER_CLASS).orElseThrow());
        String kept = ZK_RENDERERS.contains(renderer) ? renderer : STOCK_RENDERER;
        out.getDocumentElement().appendChild(textElement(out, RENDERER_CLASS, kept));
    }

    /** The message loaders the project names that ZK's own languages name; a copy of zul needs {@code msgzul}. */
    private static void appendZkMessageLoaders(Element projectRoot, Document out) {
        ProjectZkXmlOverlay.children(projectRoot, MESSAGE_LOADER_CLASS).stream()
                .map(ProjectZkXmlOverlay::text)
                .filter(ZK_MESSAGE_LOADERS::contains)
                .forEach(loader -> out.getDocumentElement()
                        .appendChild(textElement(out, MESSAGE_LOADER_CLASS, loader)));
    }

    /**
     * Each template the project defines, naming the project's class if ZK's own languages name it,
     * else ZK's stock one.
     */
    private static void appendStockTemplates(Element projectRoot, Document out) {
        for (StockTemplate template : STOCK_TEMPLATES) {
            firstChild(projectRoot, template.element()).ifPresent(project -> {
                Element stock = out.createElementNS(null, template.element());
                stock.appendChild(textElement(out, template.classElement(), templateClass(project, template)));
                out.getDocumentElement().appendChild(stock);
            });
        }
    }

    private static String templateClass(Element projectTemplate, StockTemplate template) {
        String projectClass = firstChild(projectTemplate, template.classElement())
                .map(ProjectZkXmlOverlay::text).orElse("");
        return template.zkClasses().contains(projectClass) ? projectClass : template.stockClass();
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
