package org.zkoss.zkpreview.hooks;

/** A public method of a controller class, with the class that declares it. */
record ControllerMethod(String owner, MethodFacts method) {

    /** {@code com.acme.OrderComposer#doSave}: the declaring class, so an agent opens the right file. */
    String handler() {
        return owner + "#" + method.name();
    }

    String name() {
        return method.name();
    }
}
