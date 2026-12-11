package org.zkoss.zkpreview.hooks;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves a Composer or ViewModel class name into a {@link ControllerClass} by reading class
 * files through the render's classloader ({@code getResourceAsStream}, which defines nothing).
 * Only the framework ancestor -- the first superclass in {@code org.zkoss} or the JDK -- is
 * loaded, to learn the composer kind; ZK's own classes may load (D24). One instance per listing,
 * caching each class name's outcome.
 */
final class ControllerClasses {

    private static final List<String> FRAMEWORK_PACKAGES = List.of("org.zkoss.", "java.", "javax.", "jakarta.");

    private final ClassLoader loader;
    private final Map<String, Object> resolved = new HashMap<>();

    ControllerClasses(ClassLoader loader) {
        this.loader = loader;
    }

    static boolean isFrameworkClass(String className) {
        for (String prefix : FRAMEWORK_PACKAGES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** @throws UnreadableClassException when the class or a superclass has no readable class file */
    ControllerClass resolve(String className) throws UnreadableClassException {
        Object outcome = resolved.computeIfAbsent(className, this::resolveUncached);
        if (outcome instanceof UnreadableClassException) {
            throw (UnreadableClassException) outcome;
        }
        return (ControllerClass) outcome;
    }

    private Object resolveUncached(String className) {
        try {
            List<ClassFacts> chain = new ArrayList<>();
            String current = className;
            while (!isFrameworkClass(current)) {
                ClassFacts facts = read(current);
                chain.add(facts);
                current = facts.superName();
            }
            return new ControllerClass(List.copyOf(chain), ControllerKind.of(loadFrameworkClass(current)));
        } catch (UnreadableClassException e) {
            return e;
        }
    }

    private ClassFacts read(String className) throws UnreadableClassException {
        byte[] bytes;
        try (InputStream in = loader.getResourceAsStream(className.replace('.', '/') + ".class")) {
            if (in == null) {
                throw new UnreadableClassException(ListenerListing.Reason.CLASS_NOT_FOUND, className);
            }
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw new UnreadableClassException(ListenerListing.Reason.CLASS_UNREADABLE, className + ": " + e);
        }
        try {
            return ClassFactsReader.read(bytes);
        } catch (RuntimeException e) {
            // ASM rejects what it cannot parse with runtime exceptions, e.g. IllegalArgumentException
            // for a class-file version newer than it knows.
            throw new UnreadableClassException(ListenerListing.Reason.CLASS_UNREADABLE, className + ": " + e);
        }
    }

    private Class<?> loadFrameworkClass(String className) throws UnreadableClassException {
        try {
            return Class.forName(className, false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            throw new UnreadableClassException(ListenerListing.Reason.CLASS_NOT_FOUND, className);
        }
    }
}
