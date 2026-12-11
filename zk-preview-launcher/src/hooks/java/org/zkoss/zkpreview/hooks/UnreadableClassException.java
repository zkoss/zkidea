package org.zkoss.zkpreview.hooks;

/** A controller class the listing cannot read; becomes one {@code undetermined} entry. */
final class UnreadableClassException extends Exception {
    private static final long serialVersionUID = 1L;

    private final ListenerListing.Reason reason;

    UnreadableClassException(ListenerListing.Reason reason, String detail) {
        super(detail, null, false, false);
        this.reason = reason;
    }

    ListenerListing.Reason reason() {
        return reason;
    }

    String detail() {
        return getMessage();
    }
}
