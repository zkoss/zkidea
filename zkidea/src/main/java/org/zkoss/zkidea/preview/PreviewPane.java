package org.zkoss.zkidea.preview;

/**
 * One open preview pane, as {@link ZulPreviewServerService} knows it: the service stops a launcher
 * once no pane uses it (#144). Compared by identity. A token the pane owns rather than the editor
 * itself, because the service keeps a closed pane's entry until the token is collected.
 */
final class PreviewPane {
}
