package org.zkoss.zkidea.preview;

import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Where the preview pane gets its embedded browser: {@link #JCEF} in the IDE, a stand-in in tests,
 * since JCEF cannot run headlessly. Like {@link PreviewBrowser}, it names no JCEF type (issue #66):
 * {@link #JCEF} reaches {@link JcefPreviewBrowser} only through a static call inside a method body,
 * which loads nothing until JCEF is known to be usable.
 */
interface PreviewBrowserFactory {

    PreviewBrowserFactory JCEF = new PreviewBrowserFactory() {
        @Override
        public JcefAvailability.Diagnosis unavailability() {
            return JcefAvailability.probe();
        }

        @Override
        public PreviewBrowser create(String url, Consumer<String> onRenderedHtml) {
            return JcefPreviewBrowser.create(url, onRenderedHtml);
        }
    };

    /** Why this IDE cannot show an embedded browser, or null when it can. */
    @Nullable JcefAvailability.Diagnosis unavailability();

    /**
     * A browser showing {@code url}, reporting the rendered DOM to {@code onRenderedHtml} when the
     * user asks for it. Called only when {@link #unavailability()} is null.
     */
    PreviewBrowser create(String url, Consumer<String> onRenderedHtml);
}
