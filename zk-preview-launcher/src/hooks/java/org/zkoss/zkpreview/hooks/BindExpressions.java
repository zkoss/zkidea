package org.zkoss.zkpreview.hooks;

import org.zkoss.bind.impl.AnnotationUtil;
import org.zkoss.bind.impl.BindEvaluatorXImpl;
import org.zkoss.bind.sys.BindEvaluatorX;
import org.zkoss.bind.xel.BindXelFactory;
import org.zkoss.zk.ui.metainfo.Annotation;
import org.zkoss.zk.ui.metainfo.PageDefinition;

import java.util.Optional;

/**
 * Compiles binding expressions with the binder's expression factory (FR-33). The only hooks class
 * that touches zkbind: {@link BindingCheck} creates it only once a page has a binding annotation,
 * and ZK cannot parse such a page without zkbind anyway.
 *
 * <p>Always ZK CE's {@link BindEvaluatorXImpl}, never the evaluator the configuration names: ZK EE
 * ({@code zkmax}) configures {@code BindEvaluatorXImplEx}, whose expressions are parsed only when
 * first evaluated, while this one builds the expression -- syntax and function lookup -- at parse
 * time. Both use the same ZEL parser, so the check needs no evaluation, and never calls a function
 * the expression names.
 */
final class BindExpressions {

    private final BindEvaluatorX evaluator;

    /** An evaluator with the page's taglib functions, as the binder resolves {@code c:cat(...)}. */
    BindExpressions(PageDefinition page) {
        evaluator = new BindEvaluatorXImpl(page.getTaglibMapper(), BindXelFactory.class);
    }

    /** ZEL's message when it cannot build {@code expression}; empty when it can. */
    Optional<String> buildError(String expression) {
        try {
            evaluator.parseExpressionX(null, expression, Object.class);
            return Optional.empty();
        } catch (RuntimeException e) {
            return Optional.of(firstLine(e.getMessage()));
        }
    }

    /**
     * The binder's own message when {@code values} -- the values one annotation holds for an
     * argument -- are more than it accepts; empty when they are not. The binder's own test, so the
     * rule and the message cannot drift from it.
     */
    Optional<String> singleValueError(String[] values, Annotation annotation) {
        try {
            AnnotationUtil.testString(values, annotation);
            return Optional.empty();
        } catch (RuntimeException e) {
            return Optional.of(firstLine(e.getMessage()));
        }
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "";
        }
        int end = message.indexOf('\n');
        return end < 0 ? message : message.substring(0, end);
    }
}
