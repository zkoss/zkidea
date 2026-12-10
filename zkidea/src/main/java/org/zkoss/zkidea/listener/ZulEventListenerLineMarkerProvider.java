package org.zkoss.zkidea.listener;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;

import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo;
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerProvider;
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder;
import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.util.XmlTagUtil;
import org.jetbrains.annotations.NotNull;

/**
 * Puts a lightning icon on each ZUL component tag that has event listeners (issue #97). The
 * tooltip summarises them, Go to Related Symbol offers their handlers, and a click opens
 * {@link EventListenerPopup}.
 * <p>
 * All work reads the cached {@link ZulListenerModel}; the popup rows are built only on click.
 */
public final class ZulEventListenerLineMarkerProvider extends RelatedItemLineMarkerProvider {

    private static final String NAME = "ZK event listeners";

    @Override
    public @NotNull String getName() {
        return NAME;
    }

    @Override
    public @NotNull Icon getIcon() {
        return EventListenerIcons.LISTENER;
    }

    @Override
    protected void collectNavigationMarkers(
            @NotNull PsiElement element,
            @NotNull Collection<? super RelatedItemLineMarkerInfo<?>> result) {
        // A line marker must sit on a leaf; the start tag's name token marks its tag once.
        if (!(element.getParent() instanceof XmlTag tag)
                || XmlTagUtil.getStartTagNameElement(tag) != element
                || !(element.getContainingFile() instanceof XmlFile file)) {
            return;
        }
        List<ListenerEntry> entries = ZulListenerModel.of(file).entriesOf(tag);
        if (entries.isEmpty()) {
            return;
        }
        result.add(NavigationGutterIconBuilder.create(iconOf(entries))
                .setTargets(targetsOf(entries))
                .setTooltipText(ListenerSummary.of(entries))
                .createLineMarkerInfo(element, (event, nameToken) ->
                        EventListenerPopup.show(event, (XmlTag) nameToken.getParent())));
    }

    /** The hollow icon says that no listener of the tag is known for sure (plan decision D7). */
    private static Icon iconOf(List<ListenerEntry> entries) {
        return entries.stream().anyMatch(ListenerEntry::determined)
                ? EventListenerIcons.LISTENER : EventListenerIcons.UNDETERMINED;
    }

    private static List<PsiElement> targetsOf(List<ListenerEntry> entries) {
        return entries.stream()
                .map(ListenerEntry::target)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }
}
