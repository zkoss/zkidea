package org.zkoss.zkidea.listener;

import com.intellij.psi.xml.XmlTag;

/** The component tag and the event name that a {@code forward} sends an event to. */
public record ForwardTarget(XmlTag tag, String event) {
}
