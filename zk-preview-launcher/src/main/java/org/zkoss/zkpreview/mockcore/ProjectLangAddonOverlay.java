package org.zkoss.zkpreview.mockcore;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.Optional;
import java.util.Set;

/**
 * Builds the copy of a project's classpath {@code metainfo/zk/lang-addon.xml} that ZK reads in the
 * preview (#118): the add-on's component definitions and client resources, so pages that use those
 * components still render, its look-only library properties, under the rule {@code zk.xml} uses
 * ({@link ProjectZkXmlOverlay#keptLibraryProperty}), and its {@code <zscript>}; nothing else. Pure:
 * no I/O, so {@link ClasspathZkXml} owns reading and writing.
 *
 * <p>An allow-list, as for {@code zk.xml} ({@link ProjectZkXmlOverlay}): ZK's
 * {@code DefinitionLoaders} instantiates a {@code <message-loader-class>} while it loads the add-on,
 * initialises a {@code <version-class>}, and applies {@code <library-property>} (some keys name
 * classes) and {@code <system-property>} to the whole JVM; template, renderer and dynamic-tag
 * elements name classes too. {@code doc/zul_preview_spec.md} section 2.9 lists what is kept and
 * why. The file is parsed and written under the same rules as {@code zk.xml}: no DOCTYPE, the JDK's
 * own XML factories, XML 1.0 only, fail closed. Being a fresh document, the copy carries none of
 * the project file's processing instructions (ZK reads a {@code <?taglib?>} there).
 */
final class ProjectLangAddonOverlay {

    private static final String ADDON_NAME = "addon-name";
    private static final String COMPONENT = "component";
    private static final String COMPONENT_NAME = "component-name";
    private static final String ZSCRIPT = "zscript";
    private static final String ZSCRIPT_LANGUAGE = "language";

    /**
     * Top-level elements the preview keeps, each with its whole subtree: ZK reads a component
     * definition's nested elements ({@code <property>}, {@code <mold>}, {@code <annotation>}).
     * {@code <component-extends-language>} only names a language definition ZK looks up. ZK runs a
     * {@code <zscript>} when a page creates its interpreter for that zscript language (Java unless
     * {@code language} names another; {@code PageImpl.getInterpreter}), so only on a page whose own
     * zscript in that language runs, never at bootstrap; an {@code each-time="true"} one runs
     * before every script that interpreter runs ({@code GenericInterpreter.interpret}).
     */
    static final Set<String> KEPT_ELEMENTS = Set.of(ADDON_NAME, "language-name", "depends", COMPONENT,
            "component-extends-language", "javascript", "javascript-module", "stylesheet",
            ZSCRIPT);

    private static final String ROOT = "language-addon";

    private ProjectLangAddonOverlay() {
    }

    /**
     * The kept part of {@code projectXml}, named {@code source} in warnings. A file without a
     * non-empty {@code <addon-name>} is dropped, and so is a {@code <component>} without a non-empty
     * {@code <component-name>}: ZK's {@code ClassLocator} throws on either while it orders the
     * add-ons, which aborts every classpath {@code lang-addon.xml}, ZK's own included. A
     * {@code <zscript>} with an empty {@code language} is dropped too: ZK's
     * {@code DefinitionLoaders.parseLang} throws on it before it reads the add-on's components.
     */
    static ProjectZkXmlOverlay.FilteredClasspathFile filter(String source, byte[] projectXml) {
        ProjectZkXmlOverlay.Problems problems = new ProjectZkXmlOverlay.Problems(source);
        Optional<Document> project = ProjectZkXmlOverlay.parseProject(projectXml, problems);
        if (project.isEmpty()) {
            return new ProjectZkXmlOverlay.FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Element projectRoot = project.get().getDocumentElement();
        if (!ProjectZkXmlOverlay.hasText(projectRoot, ADDON_NAME)) {
            problems.add(" has no <addon-name>, which ZK requires of a classpath lang-addon.xml,"
                    + " so the preview ignores it");
            return new ProjectZkXmlOverlay.FilteredClasspathFile(Optional.empty(), problems.summary());
        }
        Document out = ProjectZkXmlOverlay.newDocument(ROOT);
        appendKeptElements(projectRoot, out, problems, KEPT_ELEMENTS);
        return new ProjectZkXmlOverlay.FilteredClasspathFile(
                Optional.of(ProjectZkXmlOverlay.serialize(out)), problems.summary());
    }

    /**
     * Copies to {@code out} each top-level element of {@code projectRoot} named in
     * {@code keptElements}, with its subtree, and each look-only library property, leaving out a
     * nameless {@code <component>} and a {@code <zscript>} with an empty language. ZK parses an
     * add-on and a language definition ({@link ProjectLangXmlOverlay}) with the same method.
     */
    static void appendKeptElements(Element projectRoot, Document out, ProjectZkXmlOverlay.Problems problems,
            Set<String> keptElements) {
        for (Element el : ProjectZkXmlOverlay.children(projectRoot)) {
            if (isNamelessComponent(el)) {
                problems.add(" has a <component> without a <component-name>, which ZK requires,"
                        + " so the preview ignores that component");
            } else if (isZscriptWithAnEmptyLanguage(el)) {
                problems.add(" has a <zscript> with an empty language attribute, which ZK refuses,"
                        + " so the preview ignores that zscript");
            } else if (ProjectZkXmlOverlay.LIBRARY_PROPERTY.equals(el.getLocalName())) {
                ProjectZkXmlOverlay.keptLibraryProperty(el, out, problems)
                        .ifPresent(out.getDocumentElement()::appendChild);
            } else if (keptElements.contains(el.getLocalName())) {
                out.getDocumentElement().appendChild(ProjectZkXmlOverlay.copy(el, out, any -> true));
            }
        }
    }

    private static boolean isNamelessComponent(Element el) {
        return COMPONENT.equals(el.getLocalName()) && !ProjectZkXmlOverlay.hasText(el, COMPONENT_NAME);
    }

    /** ZK throws only on a present but empty value, not a blank one; without one it uses Java. */
    private static boolean isZscriptWithAnEmptyLanguage(Element el) {
        return ZSCRIPT.equals(el.getLocalName()) && el.hasAttribute(ZSCRIPT_LANGUAGE)
                && el.getAttribute(ZSCRIPT_LANGUAGE).isEmpty();
    }
}
