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
import java.io.IOException;
import java.io.StringReader;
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
 * of the project's own {@code WEB-INF/zk.xml}, followed by the launcher's bundled
 * {@code /preview/zk.xml}. Pure: no I/O, so {@link MockServletContextCore} owns reading and writing.
 *
 * <p>An allow-list, not a deny-list: {@code zk.xml} has dozens of settings that name a class ZK
 * instantiates at startup or render time, any one of which would run project code behind the
 * isolation hooks' back ({@code tasks/81-config-survey.md}). Everything not listed here is dropped.
 *
 * <p>The bundled block goes last so the launcher wins every setter it shares with the project. That
 * makes the project part dangerous in one more way: ZK abandons the rest of a {@code zk.xml} at the
 * first element it rejects, bundled hooks included, and only logs it. So a kept element must also
 * have a shape ZK accepts ({@link #ZK_ACCEPTS}); one that does not is dropped and reported. An
 * unparseable project file is ignored as a whole (fail closed).
 */
final class ProjectZkXmlOverlay {

    private static final String LABEL_LOCATION_KEY = "org.zkoss.util.label.web.location";
    private static final String LIBRARY_PROPERTY = "library-property";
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

    /** Shapes ZK's ConfigParser and Devices throw on, so would cost the bundled hooks. */
    private static final Map<String, Predicate<Element>> ZK_ACCEPTS = Map.of(
            LIBRARY_PROPERTY, ProjectZkXmlOverlay::isWellFormedLibraryProperty,
            "device-config", el -> hasText(el, DEVICE_TYPE),
            "data-handler", el -> hasText(el, "name") && !children(el, "script").isEmpty());

    /** The kept elements whose child elements ZK reads; see {@link #copy}. */
    private static final Set<String> CONTAINERS = Set.of(LIBRARY_PROPERTY, "list", "data-handler");

    private static final Pattern URL_SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:");
    private static final String SOURCE = "WEB-INF/zk.xml";

    private ProjectZkXmlOverlay() {
    }

    record MergedZkXml(String xml, Optional<String> warning) {
    }

    static MergedZkXml merge(String bundledXml, Optional<String> projectXml) {
        Document bundled = parseTrusted(bundledXml);
        Document out = newDocument();
        Element root = out.createElementNS(null, "zk");
        out.appendChild(root);
        List<String> warnings = new ArrayList<>();
        if (projectXml.isPresent()) {
            appendProjectSettings(projectXml.get(), root, warnings);
        }
        for (Element el : children(bundled.getDocumentElement())) {
            root.appendChild(out.importNode(el, true));
        }
        return new MergedZkXml(serialize(out),
                warnings.isEmpty() ? Optional.empty() : Optional.of(String.join("; ", warnings)));
    }

    private static void appendProjectSettings(String projectXml, Element root, List<String> warnings) {
        Document project;
        try {
            project = parseUntrusted(projectXml);
        } catch (SAXException | IOException e) {
            warnings.add(SOURCE + " could not be read (" + describe(e) + "), so the preview ignores it");
            return;
        }
        for (Element el : children(project.getDocumentElement())) {
            keptCopy(el, root.getOwnerDocument(), warnings).ifPresent(root::appendChild);
        }
    }

    /** The part of one top-level project element the preview keeps, if any. */
    private static Optional<Element> keptCopy(Element el, Document out, List<String> warnings) {
        String name = el.getLocalName();
        if (LIBRARY_PROPERTY.equals(name)) {
            return accepted(el, warnings) && isAllowedLibraryProperty(el) ? Optional.of(copy(el, out))
                    : Optional.empty();
        }
        Set<String> allowed = ALLOWED_ELEMENTS.get(name);
        if (allowed == null) {
            return Optional.empty();
        }
        Element kept = out.createElementNS(null, name);
        for (Element child : children(el)) {
            if (allowed.contains(child.getLocalName()) && isKeptChild(child, warnings)) {
                kept.appendChild(copy(child, out));
            }
        }
        return hasSetting(kept) && accepted(kept, warnings) ? Optional.of(kept) : Optional.empty();
    }

    private static boolean isKeptChild(Element child, List<String> warnings) {
        return accepted(child, warnings)
                && (!"label-location".equals(child.getLocalName()) || isInsideDocroot(text(child)));
    }

    /** A container that only names its device type configures nothing. */
    private static boolean hasSetting(Element kept) {
        return children(kept).stream().anyMatch(c -> !DEVICE_TYPE.equals(c.getLocalName()));
    }

    private static boolean accepted(Element el, List<String> warnings) {
        Predicate<Element> rule = ZK_ACCEPTS.get(el.getLocalName());
        if (rule == null || rule.test(el)) {
            return true;
        }
        warnings.add(SOURCE + ": ignored a <" + el.getLocalName() + "> that ZK rejects (a required child"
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

    // ---- DOM plumbing --------------------------------------------------------------------------

    /**
     * A namespace-free copy: the bundled part has no namespace, and ZK matches on names. Only the
     * {@link #CONTAINERS} keep child elements; every other element keeps its attributes and its own
     * text, which is all ZK reads from it, so what ZK sees is exactly what the checks above saw.
     */
    private static Element copy(Element source, Document out) {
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
                if (CONTAINERS.contains(source.getLocalName())) {
                    target.appendChild(copy((Element) n, out));
                }
            } else if (n instanceof CDATASection) {
                target.appendChild(out.createCDATASection(n.getNodeValue()));
            } else if (n instanceof Text) {
                target.appendChild(out.createTextNode(n.getNodeValue()));
            }
        }
        return target;
    }

    private static List<Element> children(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                result.add((Element) n);
            }
        }
        return result;
    }

    private static List<Element> children(Element parent, String localName) {
        return children(parent).stream().filter(c -> localName.equals(c.getLocalName())).toList();
    }

    /** ZK's {@code IDOMs.getRequiredElementValue}: the first child of that name, with text. */
    private static boolean hasText(Element parent, String localName) {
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
    private static Document parseUntrusted(String xml) throws SAXException, IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            return quiet(f.newDocumentBuilder()).parse(new InputSource(new StringReader(xml)));
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("the JDK XML parser lacks a standard feature", e);
        }
    }

    private static Document parseTrusted(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            return quiet(f.newDocumentBuilder()).parse(new InputSource(new StringReader(xml)));
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new IllegalStateException("the launcher's bundled /preview/zk.xml is not valid XML", e);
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

    private static Document newDocument() {
        try {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("the JDK XML parser is unavailable", e);
        }
    }

    private static String serialize(Document doc) {
        try {
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            StringWriter out = new StringWriter();
            t.transform(new DOMSource(doc), new StreamResult(out));
            return out.toString();
        } catch (TransformerException e) {
            throw new IllegalStateException("could not write the merged zk.xml", e);
        }
    }
}
