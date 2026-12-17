package com.acme.previewcanary;

/**
 * A ViewModel whose getter fails, so the render fails in the binder's first load, after ZK has
 * created every component (FR-31, #155). No element is being created then, and the failure must
 * not be put on the element created last.
 */
public class ThrowingGetterViewModel {

    public String getGreeting() {
        throw new IllegalStateException("getter failure");
    }
}
