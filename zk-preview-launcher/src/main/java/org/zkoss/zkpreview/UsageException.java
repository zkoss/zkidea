package org.zkoss.zkpreview;

/**
 * A mistake in the launcher's command line. Reported as {@code error: <message>} after the usage
 * text, never as a stack trace: it is the caller's call to fix, not a crash.
 */
final class UsageException extends IllegalArgumentException {

    UsageException(String message) {
        super(message);
    }
}
