package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.util.GenericForwardComposer;
import org.zkoss.zul.Window;

/** S5 {@code onX$id}, S6b plain {@code onX}, and S7 listeners added in code: a lambda, and itself on another component. */
public class LegacyComposer extends GenericForwardComposer<Window> {

    public void onClick$cancel(Event event) {
        System.out.println("cancel");
    }

    public void onSubmit(Event event) {
        System.out.println("legacy submit");
    }

    @Override
    public void doAfterCompose(Window comp) throws Exception {
        super.doAfterCompose(comp);
        comp.addEventListener("onTimer", event -> System.out.println("timer"));
        comp.getFellow("ok").addEventListener("onFocus", this);
    }
}
