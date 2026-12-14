package org.zkoss.zkpreview.mockcore;

import org.w3c.dom.Attr;
import org.w3c.dom.CDATASection;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.Text;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Builds the {@code /WEB-INF/zk.xml} ZK sees in the preview (#81): the rendering-relevant settings
 * of the project's own {@code WEB-INF/zk.xml}, and nothing else. The project's classpath
 * {@code metainfo/zk/zk.xml} (#116) and {@code metainfo/zk/config.xml} (#118) get the same filter
 * ({@link #filterClasspathFile}). Pure: no I/O, so {@link MockServletContextCore} and
 * {@link ClasspathZkXml} own reading and writing. The
 * launcher's isolation hooks are not part of this file; ZK reads them from a separate file
 * afterwards (see {@link MockServletContextCore#ISOLATION_HOOKS_PATH}), so nothing in this one can
 * cost them.
 *
 * <p>An allow-list, not a deny-list: {@code zk.xml} has dozens of settings that name a class ZK
 * instantiates at startup or render time, any one of which would run project code behind the
 * isolation hooks' back. {@code doc/zul_preview_spec.md} section 2.9 lists what is kept, what is
 * refused and why. Everything not listed here is dropped.
 *
 * <p>ZK abandons the rest of a {@code zk.xml} at the first element it rejects and only logs it. So a
 * kept element must also have a shape ZK accepts ({@link #ZK_ACCEPTS}); one that does not is dropped
 * and reported, and the project's later settings still apply. An unparseable project file is
 * ignored as a whole (fail closed).
 */
final class ProjectZkXmlOverlay {

    private static final String LABEL_LOCATION_KEY = "org.zkoss.util.label.web.location";
    static final String LIBRARY_PROPERTY = "library-property";
    private static final String DEVICE_TYPE = "device-type";

    /** Top-level element -> the children the preview keeps from it. */
    static final Map<String, Set<String>> ALLOWED_ELEMENTS = Map.of(
            "desktop-config", Set.of("theme-uri", "disable-theme-uri"),
            "device-config", Set.of("device-type", "embed"),
            "client-config", Set.of("data-handler"),
            "system-config", Set.of("label-location"));

    /** Library-property keys that only change how the page looks; see also {@link #MOLD_SUFFIX}. */
    static final Set<String> ALLOWED_LIBRARY_KEYS = Set.of(
            "org.zkoss.theme.preferred",
            "org.zkoss.theme.marble.brand",
            "org.zkoss.theme.marble.density",
            "org.zkoss.zul.theme.browserDefault",
            "org.zkoss.zul.css.flex",
            "org.zkoss.zul.nativebar",
            "preserve-all-blank",
            "org.zkoss.zul.grid.autohidePaging",
            "org.zkoss.zul.listbox.autohidePaging",
            "org.zkoss.zul.tree.autohidePaging",
            "org.zkoss.zul.grid.responsive",
            "org.zkoss.zul.grid.responsive.columns",
            "org.zkoss.zul.listbox.responsive",
            "org.zkoss.zul.listbox.responsive.columns",
            "org.zkoss.zul.daterangebox.separator",
            "org.zkoss.zul.numberFormat",
            "org.zkoss.util.label.web.charset",
            "org.zkoss.util.label.classpath.charset",
            LABEL_LOCATION_KEY);

    /** {@code <component class>.mold}: ZK only looks these up for component classes it already loaded. */
    static final String MOLD_SUFFIX = ".mold";

    /** Shapes ZK's ConfigParser and Devices throw on, which would cost the project's later settings. */
    private static final Map<String, Predicate<Element>> ZK_ACCEPTS = Map.of(
            LIBRARY_PROPERTY, ProjectZkXmlOverlay::isWellFormedLibraryProperty,
            "device-config", el -> hasText(el, DEVICE_TYPE),
            "data-handler", el -> hasText(el, "name") && !children(el, "script").isEmpty());

    /** The kept elements whose child elements ZK reads; see {@link #copy}. */
    private static final Set<String> CONTAINERS = Set.of(LIBRARY_PROPERTY, "list", "data-handler");

    private static final Pattern URL_SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:");
    private static final String WEB_INF_SOURCE = "WEB-INF/zk.xml";
    private static final String CONFIG_NAME = "config-name";

    /** How ZK's {@code ClassLocator} names and orders classpath files; its {@code ConfigParser} skips them. */
    private static final Set<String> CLASSPATH_IDENTITY = Set.of(CONFIG_NAME, "depends");
    private static final String XML_1_0 = "1.0";

    private ProjectZkXmlOverlay() {
    }

    record FilteredZkXml(String xml, Optional<String> warning) {
    }

    /** A classpath file's kept part, or no file at all when the preview drops it. */
    record FilteredClasspathFile(Optional<String> xml, Optional<String> warning) {
    }

    /**
     * {@code projectXml} is the file's bytes, so the parser honours its byte order mark and declared
     * encoding as ZK does.
     */
    static FilteredZkXml filter(Optional<byte[]> projectXml) {
        Problems problems = new Problems(WEB_INF_SOURCE);
        Document out = newZkDocument();
        projectXml.flatMap(xml -> parseProject(xml, problems))
                .ifPresent(project -> appendKeptSettings(project, out, problems));
        return new FilteredZkXml(serialize(out), problems.summary());
    }

    /**
     * A project's classpath {@code metainfo/zk/zk.xml} (#116) or {@code metainfo/zk/config.xml}
     * (#118), named {@code source} in warnings: the allow-listed settings plus its
     * {@code <config-name>} and {@code <depends>}, as written. The file is dropped where
     * {@link #filter} would keep an empty one: ZK's {@code ClassLocator} throws on a classpath file
     * without a config name, which aborts them all, ZK's own theme setup included.
     *
     * <p>{@code config.xml} shares the format: ZK's {@code ConfigParser.parseConfigXml} ignores the
     * root's name and reads each kept element with the parser it uses for {@code zk.xml}
     * ({@code Devices.add}, {@code parseSystemConfig}, {@code parseClientConfig},
     * {@code parseLibProperty}); it never reads {@code <desktop-config>} there, so that one is inert.
     */
    static FilteredClasspathFile filterClasspathFile(String source, byte[] projectXml) {
        Problems problems = new Problems(source);
        Optional<Document> project = parseProject(projectXml, problems);
        if (project.isEmpty()) {
            return new FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Element projectRoot = project.get().getDocumentElement();
        if (!hasText(projectRoot, CONFIG_NAME)) {
            problems.add(" has no <config-name>, which ZK requires of this classpath file,"
                    + " so the preview ignores it");
            return new FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Document out = newZkDocument();
        appendClasspathIdentity(projectRoot, out);
        appendKeptSettings(project.get(), out, problems);
        return new FilteredClasspathFile(Optional.of(serialize(out)), problems.summary());
    }

    /** The project file, unless it cannot be read or is not XML 1.0; each such problem is reported. */
    static Optional<Document> parseProject(byte[] projectXml, Problems problems) {
        Document project;
        try {
            project = parseUntrusted(projectXml);
        } catch (SAXException | IOException e) {
            problems.add(" could not be read (" + describe(e) + "), so the preview ignores it");
            return Optional.empty();
        }
        // The output is XML 1.0, where a character an XML 1.1 file may hold (&#1;) is illegal.
        if (!XML_1_0.equals(project.getXmlVersion())) {
            problems.add(" is XML " + project.getXmlVersion() + ", which the preview does not support,"
                    + " so the preview ignores it");
            return Optional.empty();
        }
        return Optional.of(project);
    }

    private static void appendClasspathIdentity(Element projectRoot, Document out) {
        for (Element el : children(projectRoot)) {
            if (CLASSPATH_IDENTITY.contains(el.getLocalName())) {
                out.getDocumentElement().appendChild(copy(el, out));
            }
        }
    }

    private static void appendKeptSettings(Document project, Document out, Problems problems) {
        for (Element el : children(project.getDocumentElement())) {
            keptCopy(el, out, problems).ifPresent(out.getDocumentElement()::appendChild);
        }
    }

    /** The part of one top-level project element the preview keeps, if any. */
    private static Optional<Element> keptCopy(Element el, Document out, Problems problems) {
        String name = el.getLocalName();
        if (LIBRARY_PROPERTY.equals(name)) {
            return keptLibraryProperty(el, out, problems);
        }
        Set<String> allowed = ALLOWED_ELEMENTS.get(name);
        if (allowed == null) {
            return Optional.empty();
        }
        Element kept = out.createElementNS(null, name);
        for (Element child : children(el)) {
            if (allowed.contains(child.getLocalName()) && isKeptChild(child, problems)) {
                kept.appendChild(copy(child, out));
            }
        }
        return hasSetting(kept) && accepted(kept, problems) ? Optional.of(kept) : Optional.empty();
    }

    /**
     * The copy of a project {@code <library-property>} the preview keeps: one in a shape ZK
     * accepts, with a look-only key. A project {@code lang-addon.xml} applies the same rule
     * ({@link ProjectLangAddonOverlay}).
     */
    static Optional<Element> keptLibraryProperty(Element el, Document out, Problems problems) {
        return accepted(el, problems) && isAllowedLibraryProperty(el) ? Optional.of(copy(el, out))
                : Optional.empty();
    }

    private static boolean isKeptChild(Element child, Problems problems) {
        return accepted(child, problems)
                && (!"label-location".equals(child.getLocalName()) || isInsideDocroot(text(child)));
    }

    /** A container that only names its device type configures nothing. */
    private static boolean hasSetting(Element kept) {
        return children(kept).stream().anyMatch(c -> !DEVICE_TYPE.equals(c.getLocalName()));
    }

    private static boolean accepted(Element el, Problems problems) {
        Predicate<Element> rule = ZK_ACCEPTS.get(el.getLocalName());
        if (rule == null || rule.test(el)) {
            return true;
        }
        problems.add(": ignored a <" + el.getLocalName() + "> that ZK rejects (a required child"
                + " is missing or empty)");
        return false;
    }

    private static boolean isAllowedLibraryProperty(Element el) {
        String key = text(children(el, "name").get(0));
        if (LABEL_LOCATION_KEY.equals(key)) {
            List<Element> values = new ArrayList<>(children(el, "value"));
            children(el, "list").forEach(list -> values.addAll(children(list, "value")));
            return values.stream().allMatch(v -> isInsideDocroot(text(v)));
        }
        return ALLOWED_LIBRARY_KEYS.contains(key) || key.endsWith(MOLD_SUFFIX);
    }

    /** {@code ConfigParser.parseLibProperty}: a name, and exactly one of a value or a non-empty list. */
    private static boolean isWellFormedLibraryProperty(Element el) {
        boolean hasValue = !children(el, "value").isEmpty();
        List<Element> lists = children(el, "list");
        boolean hasList = !lists.isEmpty();
        return hasText(el, "name") && hasValue != hasList
                && (hasValue || !children(lists.get(0), "value").isEmpty());
    }

    /**
     * A docroot-relative path: no URL scheme ({@code file:}, {@code http:}, a Windows drive), no
     * {@code ~./} classpath prefix, and no {@code ..} segment. ZK reads label files from such a value
     * through the mock context, which confines it to the docroot.
     */
    static boolean isInsideDocroot(String path) {
        return !path.isEmpty() && !path.startsWith("~") && !URL_SCHEME.matcher(path).find()
                && Arrays.stream(path.split("[/\\\\]")).noneMatch(".."::equals);
    }

    /** The problems found in one project file, each reported under that file's name. */
    static final class Problems {
        private final String source;
        private final List<String> reports = new ArrayList<>();

        Problems(String source) {
            this.source = source;
        }

        /** {@code problem} continues a sentence that starts with the file's name. */
        void add(String problem) {
            reports.add(source + problem);
        }

        Optional<String> summary() {
            return reports.isEmpty() ? Optional.empty() : Optional.of(String.join("; ", reports));
        }
    }

    // ---- DOM plumbing --------------------------------------------------------------------------

    /**
     * A namespace-free copy: ZK matches on names, and the output declares no namespace. Only the
     * {@link #CONTAINERS} keep child elements, and only those ZK reads; every other element keeps its
     * attributes and its own text, which is all ZK reads from it, so what ZK sees is exactly what the
     * checks above saw.
     */
    private static Element copy(Element source, Document out) {
        return copy(source, out, el -> CONTAINERS.contains(el.getLocalName()));
    }

    /** {@link #copy(Element, Document)}, keeping the child elements of those {@code keepsChildren} accepts. */
    static Element copy(Element source, Document out, Predicate<Element> keepsChildren) {
        Element target = out.createElementNS(null, source.getLocalName());
        NamedNodeMap attributes = source.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr a = (Attr) attributes.item(i);
            if (a.getNamespaceURI() == null) {
                target.setAttribute(a.getLocalName(), a.getValue());
            }
        }
        for (Node n = source.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                if (keepsChildren.test(source) && isReadByZk((Element) n)) {
                    target.appendChild(copy((Element) n, out, keepsChildren));
                }
            } else if (n instanceof CDATASection) {
                target.appendChild(out.createCDATASection(n.getNodeValue()));
            } else if (n instanceof Text) {
                target.appendChild(out.createTextNode(n.getNodeValue()));
            }
        }
        return target;
    }

    /** The child elements ZK reads; see {@link #isReadByZk}. */
    static List<Element> children(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && isReadByZk((Element) n)) {
                result.add((Element) n);
            }
        }
        return result;
    }

    /**
     * ZK's idom matches elements by their tag name, prefix included, so ZK never reads an element
     * such as {@code <x:library-property>}. An element in a default namespace has no prefix and is read.
     */
    private static boolean isReadByZk(Element el) {
        return el.getPrefix() == null;
    }

    private static List<Element> children(Element parent, String localName) {
        return children(parent).stream().filter(c -> localName.equals(c.getLocalName())).toList();
    }

    /** ZK's {@code IDOMs.getRequiredElementValue}: the first child of that name, with text. */
    static boolean hasText(Element parent, String localName) {
        List<Element> matches = children(parent, localName);
        return !matches.isEmpty() && !text(matches.get(0)).isEmpty();
    }

    /**
     * The element's own text and CDATA, trimmed, as ZK's idom {@code getText(true)} reads it; text
     * inside nested elements is not part of it.
     */
    private static String text(Element el) {
        StringBuilder sb = new StringBuilder();
        for (Node n = el.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Text) {
                sb.append(n.getNodeValue());
            }
        }
        return sb.toString().trim();
    }

    private static String describe(Exception e) {
        return e instanceof SAXParseException p && p.getLineNumber() > 0
                ? "line " + p.getLineNumber() + ": " + p.getMessage()
                : e.getMessage();
    }

    /**
     * The project's file is untrusted input: no DOCTYPE at all, so no external entity or DTD can be
     * fetched. A {@code zk.xml} has no use for one.
     */
    private static Document parseUntrusted(byte[] xml) throws SAXException, IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newDefaultInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            return quiet(f.newDocumentBuilder()).parse(new InputSource(new ByteArrayInputStream(xml)));
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("the JDK XML parser lacks a standard feature", e);
        }
    }

    /** The default handler prints "[Fatal Error]" to stderr before throwing; the caller reports it. */
    private static DocumentBuilder quiet(DocumentBuilder builder) {
        builder.setErrorHandler(new ErrorHandler() {
            @Override
            public void warning(SAXParseException e) {
            }

            @Override
            public void error(SAXParseException e) throws SAXException {
                throw e;
            }

            @Override
            public void fatalError(SAXParseException e) throws SAXException {
                throw e;
            }
        });
        return builder;
    }

    /** An empty {@code <zk>} document, without a namespace. */
    private static Document newZkDocument() {
        return newDocument("zk");
    }

    /** An empty document whose root is {@code rootName}, without a namespace. */
    static Document newDocument(String rootName) {
        try {
            Document doc = DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder().newDocument();
            doc.appendChild(doc.createElementNS(null, rootName));
            return doc;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("the JDK XML parser is unavailable", e);
        }
    }

    static String serialize(Document doc) {
        try {
            Transformer t = TransformerFactory.newDefaultInstance().newTransformer();
            t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            StringWriter out = new StringWriter();
            t.transform(new DOMSource(doc), new StreamResult(out));
            return out.toString();
        } catch (TransformerException e) {
            throw new IllegalStateException("could not write the filtered project file", e);
        }
    }
}
