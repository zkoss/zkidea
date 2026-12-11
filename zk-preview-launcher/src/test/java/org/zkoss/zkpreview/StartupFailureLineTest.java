package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;

import java.net.BindException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * #139: the last stderr line of a failed start is {@code error: <reason>} (README, {@code --help}); the
 * IntelliJ plugin keeps only the tail of that output, so the reason must fit on that one line.
 */
class StartupFailureLineTest {

    @Test
    void aOneLineMessageFollowsTheClassName() {
        assertEquals("error: java.net.BindException: Address already in use",
                Main.startupFailureLine(new BindException("Address already in use")));
    }

    /** A ZK {@code UiException} with a locator puts the location on lines of its own. */
    @Test
    void aMultiLineMessageKeepsItsFirstLine() {
        assertEquals("error: java.lang.IllegalStateException: Failed to bootstrap",
                Main.startupFailureLine(new IllegalStateException("Failed to bootstrap\nfile:/a/zk.xml:3:7")));
    }

    @Test
    void aWindowsLineBreakEndsTheFirstLineToo() {
        assertEquals("error: java.lang.IllegalStateException: Failed to bootstrap",
                Main.startupFailureLine(new IllegalStateException("Failed to bootstrap\r\nfile:/a/zk.xml:3:7")));
    }

    @Test
    void withoutAMessageTheClassNameIsTheReason() {
        assertEquals("error: java.lang.NullPointerException",
                Main.startupFailureLine(new NullPointerException()));
    }
}
