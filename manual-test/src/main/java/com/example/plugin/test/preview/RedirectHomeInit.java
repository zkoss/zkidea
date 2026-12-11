package com.example.plugin.test.preview;

import java.util.Map;

import org.zkoss.zk.ui.Executions;
import org.zkoss.zk.ui.Page;
import org.zkoss.zk.ui.util.Initiator;

/**
 * The "not logged in, go elsewhere" guard of issue #68: an Initiator that redirects before the
 * page is composed. Used by {@code preview/redirect-on-init.zul}.
 */
public class RedirectHomeInit implements Initiator {

    @Override
    public void doInit(Page page, Map<String, Object> args) throws Exception {
        Executions.sendRedirect("/");
    }
}
