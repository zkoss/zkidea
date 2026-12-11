package org.zkoss.zkpreview.hooks;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads {@link ClassFacts} from a class file's bytes with ASM, so the listing never loads (let
 * alone initializes) a project's Composer or ViewModel class (D24): loading one could pull in its
 * whole dependency graph, run static initializers, or fail on a type missing from the classpath.
 */
final class ClassFactsReader extends ClassVisitor {

    private static final int ASM_API = Opcodes.ASM9;
    private static final String ADD_EVENT_LISTENER = "addEventListener";
    private static final String VALUE_ELEMENT = "value";

    private String name;
    private String superName;
    private final List<MethodFacts> methods = new ArrayList<>();

    private ClassFactsReader() {
        super(ASM_API);
    }

    /** @throws IllegalArgumentException and other runtime exceptions for bytes ASM cannot parse */
    static ClassFacts read(byte[] classFile) {
        ClassFactsReader reader = new ClassFactsReader();
        // SKIP_FRAMES, not SKIP_CODE: the code holds the line numbers and the addEventListener calls.
        new ClassReader(classFile).accept(reader, ClassReader.SKIP_FRAMES);
        return new ClassFacts(reader.name, reader.superName, List.copyOf(reader.methods));
    }

    @Override
    public void visit(int version, int access, String name, String signature, String superName,
            String[] interfaces) {
        this.name = binaryName(name);
        this.superName = superName == null ? null : binaryName(superName);
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
            String[] exceptions) {
        return new MethodFactsVisitor(access, name, descriptor);
    }

    private static String binaryName(String internalName) {
        return internalName.replace('/', '.');
    }

    private final class MethodFactsVisitor extends MethodVisitor {
        private final int access;
        private final String methodName;
        private final String descriptor;
        private final Map<String, List<String>> annotations = new LinkedHashMap<>();
        private int firstLine = MethodFacts.NO_LINE;
        private boolean callsAddEventListener;

        MethodFactsVisitor(int access, String methodName, String descriptor) {
            super(ASM_API);
            this.access = access;
            this.methodName = methodName;
            this.descriptor = descriptor;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String annotationDescriptor, boolean visible) {
            List<String> values = new ArrayList<>();
            annotations.put(annotationDescriptor, values);
            return new ValueCollector(values);
        }

        @Override
        public void visitLineNumber(int line, Label start) {
            if (firstLine == MethodFacts.NO_LINE) {
                firstLine = line;
            }
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
            if (ADD_EVENT_LISTENER.equals(name)) {
                callsAddEventListener = true;
            }
        }

        @Override
        public void visitEnd() {
            methods.add(new MethodFacts(methodName, descriptor, access, annotations, firstLine,
                    callsAddEventListener));
        }
    }

    /** Collects the strings of an annotation's {@code value} element: one {@code String}, or a {@code String[]}. */
    private static final class ValueCollector extends AnnotationVisitor {
        private final List<String> values;

        ValueCollector(List<String> values) {
            super(ASM_API);
            this.values = values;
        }

        @Override
        public void visit(String name, Object value) {
            if ((name == null || VALUE_ELEMENT.equals(name)) && value instanceof String) {
                values.add((String) value);
            }
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            return VALUE_ELEMENT.equals(name) ? this : null;
        }
    }
}
