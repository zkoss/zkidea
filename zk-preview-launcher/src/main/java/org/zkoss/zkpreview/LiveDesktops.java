package org.zkoss.zkpreview;

import org.zkoss.zkpreview.mockcore.MockHttpServletRequestCore;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The desktops of controllers-on renders that stay live for server events (FR-34), each by its
 * desktop id with the render request that holds its session. Capped: past the limit the oldest
 * render's session is ended, as a container ends an expired one, so a long-running launcher does
 * not keep every page it ever rendered.
 */
final class LiveDesktops {

    private final int limit;
    private final Consumer<MockHttpServletRequestCore> endSession;
    private final Map<String, MockHttpServletRequestCore> byDesktopId = new LinkedHashMap<>();

    LiveDesktops(int limit, Consumer<MockHttpServletRequestCore> endSession) {
        this.limit = limit;
        this.endSession = endSession;
    }

    /** Keeps {@code render}'s session for desktop {@code desktopId}, ending the oldest past the limit. */
    void keep(String desktopId, MockHttpServletRequestCore render) {
        List<MockHttpServletRequestCore> evicted = new ArrayList<>();
        synchronized (this) {
            byDesktopId.put(desktopId, render);
            Iterator<MockHttpServletRequestCore> oldest = byDesktopId.values().iterator();
            while (byDesktopId.size() > limit) {
                evicted.add(oldest.next());
                oldest.remove();
            }
        }
        evicted.forEach(endSession);
    }

    /** The render request holding the session of desktop {@code desktopId}, if it is still live. */
    synchronized Optional<MockHttpServletRequestCore> find(String desktopId) {
        return Optional.ofNullable(byDesktopId.get(desktopId));
    }

    /** Ends every live session; for the engine's close. */
    void endAll() {
        List<MockHttpServletRequestCore> all;
        synchronized (this) {
            all = new ArrayList<>(byDesktopId.values());
            byDesktopId.clear();
        }
        all.forEach(endSession);
    }
}
