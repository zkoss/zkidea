package com.example.plugin.test.listener;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.util.Clients;
import org.zkoss.zk.ui.util.GenericForwardComposer;
import org.zkoss.zul.Window;

/** Issue #97 fixture: the naming conventions of a {@code GenericForwardComposer}. */
public class LegacyComposer extends GenericForwardComposer<Window> {

    /** S6: {@code onClick} of the {@code cancel} button. */
    public void onClick$cancel(Event event) {
        Clients.showNotification("cancel");
    }

    /** A plain {@code onX} method: registered on {@code legacyWin}, where {@code ok} forwards. */
    public void onSubmit(Event event) {
        Clients.showNotification("legacy submit");
    }

    /** S7: a listener added in code, listed on {@code legacyWin} as undetermined. */
    @Override
    public void doAfterCompose(Window comp) throws Exception {
        super.doAfterCompose(comp);
        comp.addEventListener("onTimer", event -> Clients.showNotification("timer"));
    }
}
