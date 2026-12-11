package org.zkoss.zkpreview.hooks;

import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A Composer or ViewModel as its class files describe it: the project's own classes from the
 * named one up (read as bytes, never loaded) and the kind its framework ancestor gives it.
 *
 * @param projectChain the named class first, then each superclass up to the framework ancestor
 */
record ControllerClass(List<ClassFacts> projectChain, ControllerKind kind) {

    /** Method access flags that keep a method out of {@code Class.getMethods()}-style wiring. */
    private static final int NOT_WIRED = Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE;

    /**
     * The public instance methods ZK's reflection would see in the project's classes, an override
     * counted once at its most specific class. Synthetic and bridge methods are left out: javac
     * copies a method's annotations onto its bridge, which would list a handler twice.
     */
    List<ControllerMethod> publicMethods() {
        List<ControllerMethod> methods = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ClassFacts cls : projectChain) {
            for (MethodFacts method : cls.methods()) {
                boolean wired = (method.access() & Opcodes.ACC_PUBLIC) != 0 && (method.access() & NOT_WIRED) == 0;
                if (wired && seen.add(method.name() + method.descriptor())) {
                    methods.add(new ControllerMethod(cls.name(), method));
                }
            }
        }
        return methods;
    }

    /** {@code Class#method} of every project method that calls an {@code addEventListener}. */
    List<String> addEventListenerCallers() {
        List<String> callers = new ArrayList<>();
        for (ClassFacts cls : projectChain) {
            for (MethodFacts method : cls.methods()) {
                if (method.callsAddEventListener()) {
                    callers.add(cls.name() + "#" + method.name());
                }
            }
        }
        return callers;
    }
}
