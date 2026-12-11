package org.zkoss.zkpreview.hooks;

import java.util.List;

/**
 * What one class file says, read by {@link ClassFactsReader}.
 *
 * @param name      binary name, e.g. {@code com.acme.OrderComposer}
 * @param superName binary name of the superclass; {@code null} only for {@code java.lang.Object}
 */
record ClassFacts(String name, String superName, List<MethodFacts> methods) {
}
