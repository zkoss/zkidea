package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.Components;
import org.zkoss.zk.ui.IdSpace;
import org.zkoss.zk.ui.event.Events;
import org.zkoss.zk.ui.metainfo.Annotation;
import org.zkoss.zk.ui.metainfo.ZScript;
import org.zkoss.zk.ui.sys.ComponentCtrl;

import java.util.List;
import java.util.Optional;

/**
 * The listeners a ZUL tag declares on itself, read off the rendered component: S1 zscript event
 * handlers, S2 MVVM commands (with their ViewModel method, from its class file), S3 forwards and
 * S8 client listeners.
 */
final class DeclaredListeners {

    /** The two MVVM bindings that listen to an event, and the ViewModel annotation each resolves to. */
    private enum CommandBinding {
        COMMAND("command", ListenerSource.COMMAND, "Lorg/zkoss/bind/annotation/Command;"),
        GLOBAL_COMMAND("global-command", ListenerSource.GLOBAL_COMMAND, "Lorg/zkoss/bind/annotation/GlobalCommand;");

        private final String annotationName;
        private final ListenerSource source;
        private final String handlerAnnotation;

        CommandBinding(String annotationName, ListenerSource source, String handlerAnnotation) {
            this.annotationName = annotationName;
            this.source = source;
            this.handlerAnnotation = handlerAnnotation;
        }

        static Optional<CommandBinding> named(String annotationName) {
            for (CommandBinding binding : values()) {
                if (binding.annotationName.equals(annotationName)) {
                    return Optional.of(binding);
                }
            }
            return Optional.empty();
        }
    }

    private static final String VIEW_MODEL_PROPERTY = "viewModel";
    private static final String INIT_ANNOTATION = "init";
    private static final String VALUE_ATTRIBUTE = "value";
    /** The separator of a {@code GenericForwardComposer} method name, {@code onClick$cancel}. */
    private static final char FORWARD_METHOD_SEPARATOR = '$';
    /** The two quote characters around a literal annotation value, {@code 'save'}. */
    private static final int QUOTES_LENGTH = 2;

    private final ListenerListing listing;
    private final ControllerClasses classes;
    private final ZkInternals internals;

    DeclaredListeners(ListenerListing listing, ControllerClasses classes, ZkInternals internals) {
        this.listing = listing;
        this.classes = classes;
        this.internals = internals;
    }

    void add(Component comp) {
        addEventHandlers(comp);
        addCommands(comp);
        addForwards(comp);
        addClientListeners(comp);
    }

    /**
     * S1. ZK pads a handler's text with one newline per line above it, so the padding tells the line
     * its text starts on -- the start tag's last line for an attribute, the {@code <attribute>}
     * element's for that form. The two forms are otherwise the same {@code ZScript}.
     */
    private void addEventHandlers(Component comp) {
        ComponentCtrl ctrl = (ComponentCtrl) comp;
        for (String event : ctrl.getEventHandlerNames()) {
            ZScript script = ctrl.getEventHandler(event);
            ListenerRow row = new ListenerRow(event, ListenerSource.ZSCRIPT);
            String content = script == null ? null : script.getRawContent();
            if (content != null) {
                row.detail(content.strip()).line(leadingNewlines(content) + 1);
            }
            listing.add(comp, row);
        }
    }

    private void addCommands(Component comp) {
        ComponentCtrl ctrl = (ComponentCtrl) comp;
        for (String property : ctrl.getAnnotatedProperties()) {
            if (property == null || !Events.isValid(property)) {
                continue;
            }
            for (Annotation annotation : ctrl.getAnnotations(property)) {
                Optional<CommandBinding> binding = CommandBinding.named(annotation.getName());
                if (binding.isPresent()) {
                    addCommand(comp, property, binding.get(), annotation.getAttribute(VALUE_ATTRIBUTE));
                }
            }
        }
    }

    private void addCommand(Component comp, String event, CommandBinding binding, String value) {
        ListenerRow row = new ListenerRow(event, binding.source);
        Optional<String> command = literal(value);
        if (command.isEmpty()) {
            listing.add(comp, row.detail(value));
            listing.undetermined(comp, ListenerListing.Reason.NON_LITERAL_COMMAND, value);
            return;
        }
        row.detail(command.get());
        commandHandler(comp, binding, command.get()).ifPresent(row::handler);
        listing.add(comp, row);
    }

    /** The method of the nearest ViewModel that answers {@code command}; empty if none or unreadable. */
    private Optional<ControllerMethod> commandHandler(Component comp, CommandBinding binding, String command) {
        Optional<String> init = viewModelInit(comp);
        if (init.isEmpty()) {
            return Optional.empty();
        }
        Optional<String> viewModel = literal(init.get());
        if (viewModel.isEmpty()) {
            listing.undetermined(comp, ListenerListing.Reason.NON_LITERAL_VIEW_MODEL, init.get());
            return Optional.empty();
        }
        try {
            return answeringMethod(classes.resolve(viewModel.get()), binding, command);
        } catch (UnreadableClassException e) {
            listing.undetermined(comp, e.reason(), e.detail());
            return Optional.empty();
        }
    }

    /** As the binder matches: {@code @Command("save")}, or a bare {@code @Command} on a method named {@code save}. */
    private static Optional<ControllerMethod> answeringMethod(ControllerClass viewModel, CommandBinding binding,
            String command) {
        for (ControllerMethod method : viewModel.publicMethods()) {
            List<String> names = method.method().annotationValues(binding.handlerAnnotation);
            boolean answers = names != null
                    && (names.isEmpty() ? method.name().equals(command) : names.contains(command));
            if (answers) {
                return Optional.of(method);
            }
        }
        return Optional.empty();
    }

    /** The raw {@code @init(...)} of the nearest {@code viewModel} at or above {@code comp}. */
    private static Optional<String> viewModelInit(Component comp) {
        for (Component c = comp; c != null; c = c.getParent()) {
            Annotation init = ((ComponentCtrl) c).getAnnotation(VIEW_MODEL_PROPERTY, INIT_ANNOTATION);
            if (init != null) {
                return Optional.ofNullable(init.getAttribute(VALUE_ATTRIBUTE));
            }
        }
        return Optional.empty();
    }

    private void addForwards(Component comp) {
        for (ZkInternals.Forward forward : internals.forwards(comp)) {
            String targetEvent = forward.targetEvent() == null ? forward.event() : forward.targetEvent();
            if (targetEvent.indexOf(FORWARD_METHOD_SEPARATOR) >= 0) {
                // Not from the ZUL: a running GenericForwardComposer adds one forward per onX$id
                // method (ConventionWires.addForwards), already listed as a forwardComposer row.
                continue;
            }
            ListenerRow row = new ListenerRow(forward.event(), ListenerSource.FORWARD);
            Component target = forwardTarget(comp, forward.target());
            if (target == null) {
                String path = String.valueOf(forward.target());
                row.detail(path + "." + targetEvent);
                listing.warning(ListenerListing.WarningKind.FORWARD_TARGET_NOT_FOUND, path, listing.locator(comp));
            } else {
                row.target(listing.locator(target) + "." + targetEvent);
            }
            listing.add(comp, row);
        }
    }

    /** Mirrors {@code AbstractComponent.resolveForwardTarget}; {@code null} when the path names nothing. */
    private static Component forwardTarget(Component comp, Object target) {
        if (target instanceof Component) {
            return (Component) target;
        }
        if (target == null) {
            IdSpace owner = comp.getSpaceOwner();
            return owner instanceof Component ? (Component) owner : comp.getRoot();
        }
        try {
            return Components.pathToComponent((String) target, comp);
        } catch (RuntimeException e) {
            // ZK throws for a path segment it cannot find; at click time that forward goes nowhere.
            return null;
        }
    }

    private void addClientListeners(Component comp) {
        for (String event : comp.getWidgetListenerNames()) {
            listing.add(comp, new ListenerRow(event, ListenerSource.CLIENT).detail(comp.getWidgetListener(event)));
        }
    }

    /** The text of a quoted annotation value ({@code 'save'}); empty for an expression ({@code vm.next}). */
    private static Optional<String> literal(String value) {
        boolean quoted = value != null && value.length() >= QUOTES_LENGTH
                && (value.charAt(0) == '\'' || value.charAt(0) == '"')
                && value.charAt(value.length() - 1) == value.charAt(0);
        return quoted ? Optional.of(value.substring(1, value.length() - 1)) : Optional.empty();
    }

    private static int leadingNewlines(String text) {
        int count = 0;
        while (count < text.length() && text.charAt(count) == '\n') {
            count++;
        }
        return count;
    }
}
