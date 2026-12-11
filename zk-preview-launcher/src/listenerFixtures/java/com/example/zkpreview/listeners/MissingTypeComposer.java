package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.util.GenericForwardComposer;
import org.zkoss.zul.Window;

/**
 * Its handler's signature names {@link AbsentType}, which the render classpath lacks, so
 * {@code getMethods()} on this class throws {@code NoClassDefFoundError}. Reading its bytes does not.
 */
public class MissingTypeComposer extends GenericForwardComposer<Window> {

    public void onClick$btn(AbsentType detail) {
        System.out.println("btn");
    }
}
