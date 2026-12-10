package org.zkoss.zkidea.listener;

import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.JList;

import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.PsiNavigateUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The popup listing the event listeners of one component tag. Each forward is followed to the
 * listeners its target has for the forwarded event, so a row ends at the handler that runs.
 * Choosing a row with a target navigates to it; client rows have none (plan decision D4).
 */
final class EventListenerPopup {

    private static final String CHAIN_SEPARATOR = " → ";
    private static final String HANDLER_PREFIX = "→ ";
    private static final String NO_HANDLER = "(no handler)";
    private static final String CYCLE = "(cycle)";
    private static final String UNDETERMINED = " (cannot be determined)";
    private static final String TITLE_PREFIX = "Event listeners of ";
    private static final String ID = "id";

    private EventListenerPopup() {
    }

    /** Opens the popup for {@code tag} at the clicked gutter icon. */
    static void show(MouseEvent event, XmlTag tag) {
        if (!(tag.getContainingFile() instanceof XmlFile file)) {
            return;
        }
        JBPopupFactory.getInstance()
                .createPopupChooserBuilder(rows(tag, ZulListenerModel.of(file)))
                .setTitle(title(tag))
                .setRenderer(new RowRenderer())
                .setItemChosenCallback(EventListenerPopup::navigate)
                .createPopup()
                .show(new RelativePoint(event));
    }

    /** {@code Event listeners of <button id="save">}. */
    static String title(XmlTag tag) {
        String id = tag.getAttributeValue(ID);
        String idText = id == null ? "" : " " + ID + "=\"" + id + "\"";
        return TITLE_PREFIX + "<" + tag.getName() + idText + ">";
    }

    static List<PopupRow> rows(XmlTag tag, ZulListenerModel model) {
        List<PopupRow> rows = new ArrayList<>();
        for (ListenerEntry entry : model.entriesOf(tag)) {
            new ForwardChain(model, tag, entry.event(), rows).follow(entry, "");
        }
        return rows;
    }

    /** Follows one listener of the popup's tag through any forwards, adding a row per handler. */
    private static final class ForwardChain {
        private final ZulListenerModel model;
        private final @Nullable String event;
        private final List<PopupRow> rows;
        /** The tag and event of each listener on the path being followed, to stop at a cycle. */
        private final Set<ForwardTarget> onChain = new HashSet<>();

        private ForwardChain(ZulListenerModel model, XmlTag tag, @Nullable String event,
                             List<PopupRow> rows) {
            this.model = model;
            this.event = event;
            this.rows = rows;
            onChain.add(new ForwardTarget(tag, Objects.requireNonNullElse(event, "")));
        }

        void follow(ListenerEntry entry, String detailPrefix) {
            String marker = entry.determined() ? "" : UNDETERMINED;
            String detail = detailPrefix + entry.detail() + marker;
            ForwardTarget forwardTo = entry.forwardTo();
            if (forwardTo == null) {
                rows.add(new PopupRow(event, detail, handlerText(entry.target()), entry.target()));
                return;
            }
            List<ListenerEntry> handlers = handlersOf(forwardTo);
            if (handlers.isEmpty() || onChain.contains(forwardTo)) {
                String ending = handlers.isEmpty() ? NO_HANDLER : CYCLE;
                rows.add(new PopupRow(event, detail, ending, forwardTo.tag()));
                return;
            }
            onChain.add(forwardTo);
            for (ListenerEntry handler : handlers) {
                follow(handler, detail + CHAIN_SEPARATOR);
            }
            onChain.remove(forwardTo);
        }

        /**
         * A forwarded event reaches server listeners only, not the {@code w:} ones. A listener
         * whose event is not known, such as an EL {@code apply}, may handle it too.
         */
        private List<ListenerEntry> handlersOf(ForwardTarget forwardTo) {
            return model.entriesOf(forwardTo.tag()).stream()
                    .filter(entry -> handlesEvent(entry, forwardTo.event()))
                    .filter(entry -> entry.source() != ListenerSource.CLIENT)
                    .toList();
        }

        private static boolean handlesEvent(ListenerEntry entry, String event) {
            return entry.event() == null || event.equals(entry.event());
        }
    }

    /** {@code → OrderViewModel.save()} for a method; nothing when the target is no method. */
    private static String handlerText(@Nullable PsiElement target) {
        if (!(target instanceof PsiMethod method)) {
            return "";
        }
        PsiClass owner = method.getContainingClass();
        String ownerName = owner == null ? "" : owner.getName() + ".";
        return HANDLER_PREFIX + ownerName + method.getName() + "()";
    }

    private static void navigate(PopupRow row) {
        PsiElement target = row.target();
        if (target != null && target.isValid()) {
            PsiNavigateUtil.navigate(target);
        }
    }

    /** The event, then the declaration, then the handler in grey, as in the approved mockup. */
    private static final class RowRenderer extends ColoredListCellRenderer<PopupRow> {

        @Override
        protected void customizeCellRenderer(@NotNull JList<? extends PopupRow> list, PopupRow row,
                                             int index, boolean selected, boolean hasFocus) {
            if (row.event() != null) {
                append(row.event() + PopupRow.COLUMN_SEPARATOR,
                        SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
            }
            append(row.detail());
            if (!row.handler().isEmpty()) {
                append(PopupRow.COLUMN_SEPARATOR + row.handler(),
                        SimpleTextAttributes.GRAYED_ATTRIBUTES);
            }
        }
    }

    /**
     * One row of the popup.
     *
     * @param event   the event of the popup's tag
     * @param detail  how the listener is declared, including the forwards it passes through
     * @param handler the handler method, {@code (no handler)}, or empty
     * @param target  what selecting the row navigates to, or null
     */
    record PopupRow(@Nullable String event, String detail, String handler,
                    @Nullable PsiElement target) {

        private static final String COLUMN_SEPARATOR = "  ";

        String text() {
            return Stream.of(event, detail, handler)
                    .filter(column -> column != null && !column.isEmpty())
                    .collect(Collectors.joining(COLUMN_SEPARATOR));
        }
    }
}
