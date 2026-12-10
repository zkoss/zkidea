package org.zkoss.zkidea.listener;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.xml.XmlAttributeValue;

/**
 * A {@code forward} whose target names a component that the page cannot have.
 *
 * @param forward   the {@code forward} attribute value
 * @param nameRange the name that is not found, relative to {@code forward}
 * @param path      the target path as written
 */
public record UnresolvedForward(XmlAttributeValue forward, TextRange nameRange, String path) {
}
