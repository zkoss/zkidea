package org.zkoss.zkidea.listener;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;

/**
 * The event listeners of every component in one ZUL page (issue #97), keyed by component tag
 * in document order, the forwards whose target cannot exist and the {@code @Listen} selectors
 * that select nothing. Built once per file and cached until any PSI changes.
 */
public record ZulListenerModel(Map<XmlTag, List<ListenerEntry>> entriesByTag,
                               List<UnresolvedForward> unresolvedForwards,
                               List<UnmatchedSelector> unmatchedSelectors) {

    private static final ZulListenerModel EMPTY =
            new ZulListenerModel(Map.of(), List.of(), List.of());

    public ZulListenerModel {
        entriesByTag = Collections.unmodifiableMap(new LinkedHashMap<>(entriesByTag));
        unresolvedForwards = List.copyOf(unresolvedForwards);
        unmatchedSelectors = List.copyOf(unmatchedSelectors);
    }

    /**
     * Returns the cached model of {@code file}; an empty model when it is not a ZUL page.
     * <p>
     * The cache depends on every PSI change, not only structural ones: an edit inside a Java
     * method body can change which listeners a page has.
     */
    public static ZulListenerModel of(XmlFile file) {
        if (!ZulPages.isZulPage(file)) {
            return EMPTY;
        }
        return CachedValuesManager.getCachedValue(file, () -> CachedValueProvider.Result.create(
                ZulListenerModelBuilder.build(file),
                PsiModificationTracker.getInstance(file.getProject())));
    }

    /** Returns the listeners of {@code tag}, or an empty list when it has none. */
    public List<ListenerEntry> entriesOf(XmlTag tag) {
        return entriesByTag.getOrDefault(tag, List.of());
    }
}
