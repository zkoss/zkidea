package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.util.Composer;

/**
 * S7: listener objects really registered on a component that no declared source explains -- in
 * practice the ones project code added with {@code addEventListener}, so they appear when the
 * controllers ran. Only the listener's class is known, not the method behind it.
 */
final class CodeListeners {

    /** A lambda's runtime class name, {@code com.acme.X$$Lambda$163/0x...}, varies per run; its
     * declaring class does not. */
    private static final String LAMBDA_MARKER = "$$Lambda";

    private final ListenerListing listing;
    private final ZkInternals internals;

    CodeListeners(ListenerListing listing, ZkInternals internals) {
        this.listing = listing;
        this.internals = internals;
    }

    void add(Component comp) {
        for (ZkInternals.RegisteredListener registered : internals.listeners(comp)) {
            Object listener = registered.listener();
            String className = listener.getClass().getName();
            // Already listed from what declared them: a composer registers itself on the component
            // it is applied to for its onX methods (and onEvent); ZK's own listener classes carry
            // @Listen, forwards and commands. A composer registering itself anywhere else is S7.
            boolean explained = ControllerClasses.isFrameworkClass(className)
                    || listener instanceof Composer && AppliedComposers.of(comp).contains(className);
            if (!explained) {
                listing.add(comp, new ListenerRow(registered.event(), ListenerSource.CODE)
                        .detail(declaringClass(className)));
            }
        }
    }

    private static String declaringClass(String listenerClass) {
        int lambda = listenerClass.indexOf(LAMBDA_MARKER);
        return lambda < 0 ? listenerClass : listenerClass.substring(0, lambda);
    }
}
