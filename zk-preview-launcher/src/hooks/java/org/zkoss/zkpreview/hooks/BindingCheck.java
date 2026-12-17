package org.zkoss.zkpreview.hooks;

import org.zkoss.util.resource.Locator;
import org.zkoss.zk.ui.WebApp;
import org.zkoss.zk.ui.WebApps;
import org.zkoss.zk.ui.metainfo.Annotation;
import org.zkoss.zk.ui.metainfo.AnnotationMap;
import org.zkoss.zk.ui.metainfo.ComponentInfo;
import org.zkoss.zk.ui.metainfo.NodeInfo;
import org.zkoss.zk.ui.metainfo.PageDefinition;
import org.zkoss.zk.ui.metainfo.PageDefinitions;
import org.zkoss.zk.ui.metainfo.ShadowInfo;
import org.zkoss.zk.ui.metainfo.TemplateInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@code ?bindings=json} (FR-33, #159): the MVVM annotations of a page that ZK would reject or
 * silently ignore, read from the page definition ZK's own parser builds. Nothing is rendered, so
 * annotations inside a {@code <template>} or on an element an {@code if} skips are checked too, and
 * no Composer or ViewModel runs.
 */
public final class BindingCheck {

    /** Annotations the binder handles on a property; it ignores them on an event. */
    private static final Set<String> PROPERTY_BINDINGS = Set.of("init", "load", "bind", "save", "ref");
    /** Annotations the binder handles on an event; it ignores them on a property. */
    private static final Set<String> EVENT_BINDINGS = Set.of("command", "global-command");
    /** Every annotation whose arguments the binder compiles as expressions. */
    private static final Set<String> COMPILED = Set.of("init", "load", "bind", "save", "ref", "command",
            "global-command", "converter", "validator", "template");
    private static final String VALUE_ARGUMENT = "value";
    /** As the binder tests an event attribute: {@code on} and an upper-case letter. */
    private static final int EVENT_PREFIX_LENGTH = 2;

    private final String path;
    private final PageDefinition page;
    private final List<Object> problems = new ArrayList<>();
    /** Created at the first binding annotation, so a page without one never loads a zkbind class. */
    private BindExpressions expressions;
    private boolean bindingSeen;

    private BindingCheck(String path, PageDefinition page) {
        this.path = path;
        this.page = page;
    }

    /**
     * The check of the page at {@code path} as a JSON object; empty when there is no such page. A
     * page ZK cannot parse throws ZK's parse exception, for the launcher to map as a render failure.
     * That includes every page with an annotation when zkbind is missing: ZK's parser then reads a
     * binder setting only zkbind configures, and a render fails the same way.
     */
    public static Optional<String> check(String path) {
        WebApp webApp = WebApps.getCurrent();
        Locator locator = PageDefinitions.getLocator(webApp, path);
        PageDefinition page = PageDefinitions.getPageDefinition(webApp, locator, path);
        if (page == null) {
            return Optional.empty();
        }
        BindingCheck check = new BindingCheck(path, page);
        check.walk(page, false);
        return Optional.of(answer(check.bindingSeen, check.problems));
    }

    private static String answer(boolean mvvm, List<Object> problems) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mvvm", mvvm);
        body.put("problems", problems);
        return JsonWriter.write(body);
    }

    private void walk(NodeInfo node, boolean inTemplate) {
        for (Object child : node.getChildren()) {
            if (child instanceof ComponentInfo) {
                ComponentInfo element = (ComponentInfo) child;
                checkElement(element.getTag(), element.getAnnotationMap(), inTemplate);
            } else if (child instanceof ShadowInfo) {
                // <forEach items="@load(...)">, <if test=...>, <apply>: not a ComponentInfo, but
                // annotated the same way.
                ShadowInfo shadow = (ShadowInfo) child;
                checkElement(shadow.getComponentDefinition().getName(), shadow.getAnnotationMap(), inTemplate);
            }
            if (child instanceof NodeInfo) {
                walk((NodeInfo) child, inTemplate || child instanceof TemplateInfo);
            }
        }
    }

    private void checkElement(String tag, AnnotationMap annotations, boolean inTemplate) {
        if (annotations == null) {
            return;
        }
        for (String attribute : annotations.getAnnotatedProperties()) {
            if (attribute == null) {
                continue;
            }
            for (Annotation annotation : annotations.getAnnotations(attribute)) {
                if (COMPILED.contains(annotation.getName())) {
                    bindingSeen = true;
                    checkAnnotation(new Site(tag, attribute, annotation, inTemplate));
                }
            }
        }
    }

    private void checkAnnotation(Site site) {
        String name = site.annotation.getName();
        boolean event = isEvent(site.attribute);
        boolean misplaced = (EVENT_BINDINGS.contains(name) && !event) || (PROPERTY_BINDINGS.contains(name) && event);
        if (misplaced) {
            String value = site.annotation.getAttribute(VALUE_ARGUMENT);
            report(site, "misplacedAnnotation", VALUE_ARGUMENT, value,
                    "the binder ignores @" + name + " on " + (event ? "an event" : "a non-event attribute"));
        } else {
            checkSingleValue(site);
        }
        boolean needsValue = PROPERTY_BINDINGS.contains(name) || EVENT_BINDINGS.contains(name);
        if (needsValue && site.annotation.getAttribute(VALUE_ARGUMENT) == null) {
            report(site, "missingValue", null, null, "@" + name + " has no value; an '=' inside the expression"
                    + " is read as a named argument");
            return;
        }
        checkArguments(site);
    }

    /**
     * ZK's parser files an unnamed argument and one named {@code value} under the same key, so
     * {@code @command('save', value=x)} holds two values; the binder takes exactly one and throws
     * when the page loads. Several unnamed arguments never get here: the parser keeps the last.
     */
    private void checkSingleValue(Site site) {
        String[] values = site.annotation.getAttributeValues(VALUE_ARGUMENT);
        expressions().singleValueError(values, site.annotation).ifPresent(message ->
                report(site, "multipleValues", VALUE_ARGUMENT, String.join(", ", values), message));
    }

    private void checkArguments(Site site) {
        for (Map.Entry<String, String[]> argument : site.annotation.getAttributes().entrySet()) {
            for (String expression : argument.getValue()) {
                expressions().buildError(expression).ifPresent(message ->
                        report(site, "expressionSyntax", argument.getKey(), expression, message));
            }
        }
    }

    private BindExpressions expressions() {
        if (expressions == null) {
            expressions = new BindExpressions(page);
        }
        return expressions;
    }

    private static boolean isEvent(String attribute) {
        return attribute.startsWith("on") && attribute.length() > EVENT_PREFIX_LENGTH
                && Character.isUpperCase(attribute.charAt(EVENT_PREFIX_LENGTH));
    }

    private void report(Site site, String kind, String argument, String expression, String message) {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("kind", kind);
        problem.put("file", path);
        problem.put("line", site.line().orElse(null));
        problem.put("tag", site.tag);
        problem.put("attribute", site.attribute);
        problem.put("annotation", site.annotation.getName());
        problem.put("argument", argument);
        problem.put("expression", expression);
        problem.put("inTemplate", site.inTemplate);
        problem.put("message", message);
        problems.add(problem);
    }

    /** One annotation on one attribute of one element. */
    private static final class Site {
        final String tag;
        final String attribute;
        final Annotation annotation;
        final boolean inTemplate;

        Site(String tag, String attribute, Annotation annotation, boolean inTemplate) {
            this.tag = tag;
            this.attribute = attribute;
            this.annotation = annotation;
            this.inTemplate = inTemplate;
        }

        /** The line ZK's parser recorded for the annotation; empty when it recorded none. */
        Optional<Integer> line() {
            return Optional.ofNullable(annotation.getLocation()).map(location -> location.getLineNumber());
        }
    }
}
