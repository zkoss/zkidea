package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The fourth state (#68): a page that navigated away during its own first paint. It is neither a
 * render (there is nothing to show at this URL), nor a failure (nothing went wrong), nor a miss
 * (the page exists), so each of the other three questions must answer no.
 */
class RenderResultTest {

    @Test
    void aRedirectedResultIsOnlyRedirected() {
        RenderResult r = RenderResult.redirected("/app/home");

        assertTrue(r.isRedirected());
        assertFalse(r.isSuccess(), "nothing was rendered at this URL");
        assertFalse(r.isNotServed(), "the page exists; it chose to leave");
        assertNull(r.getError(), "a redirect is not a failure");
        assertEquals(Optional.of("/app/home"), r.getRedirectTarget());
    }

    @Test
    void theOtherStatesHaveNoRedirectTarget() {
        RenderResult[] others = {
                RenderResult.success("<html/>"),
                RenderResult.failure(new RenderError(RenderPhase.PARSE, "bad", "/a.zul", null, null)),
                RenderResult.notServed(404, "no such page: /a.zul"),
        };
        for (RenderResult r : others) {
            assertFalse(r.isRedirected(), r::toJson);
            assertEquals(Optional.empty(), r.getRedirectTarget(), r::toJson);
        }
    }

    @Test
    void withControllersKeepsTheRedirect() {
        RenderResult r = RenderResult.redirected("/").withControllers(ControllerOutcome.EXECUTED, null);

        assertTrue(r.isRedirected());
        assertEquals(Optional.of("/"), r.getRedirectTarget());
        assertEquals(ControllerOutcome.EXECUTED, r.getControllers());
    }

    @Test
    void toJsonNamesTheStateWithoutTheRequestDerivedTarget() {
        assertEquals("{\"status\":\"REDIRECTED\"}", RenderResult.redirected("/\"<x>").toJson());
    }

    @Test
    void toJsonOfTheOtherStatesIsUnchanged() {
        assertEquals("{\"status\":\"SUCCESS\"}", RenderResult.success("<html/>").toJson());
        assertEquals("{\"status\":\"NOT_SERVED\",\"httpStatus\":404}",
                RenderResult.notServed(404, "no such page: /a.zul").toJson());
        RenderError error = new RenderError(RenderPhase.PARSE, "bad", "/a.zul", 3, 1);
        assertEquals("{\"status\":\"FAILURE\",\"error\":" + error.toJson() + "}",
                RenderResult.failure(error).toJson());
    }

    @Test
    void aRedirectNeedsATarget() {
        assertThrows(IllegalArgumentException.class, () -> RenderResult.redirected(null));
        assertThrows(IllegalArgumentException.class, () -> RenderResult.redirected(""));
    }
}
