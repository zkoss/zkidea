package com.example.plugin.test.marketplace;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.select.annotation.Listen;
import org.zkoss.zk.ui.util.Clients;
import org.zkoss.zul.Window;

/** Composer behind the Marketplace screenshot of the event listener gutter (#97). */
public class CheckoutComposer extends SelectorComposer<Window> {

    @Listen("onClick = #pay")
    public void pay(Event event) {
        Clients.showNotification("Paid");
    }

    @Listen("onClick = #pay; onOK = #coupon")
    public void validate(Event event) {
        Clients.showNotification("Validated");
    }
}
