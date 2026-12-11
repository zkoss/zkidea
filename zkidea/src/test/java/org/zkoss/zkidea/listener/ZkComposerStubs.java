package org.zkoss.zkidea.listener;

import com.intellij.testFramework.fixtures.JavaCodeInsightTestFixture;

/**
 * Minimal stand-ins for the ZK classes that composer analysis looks at. The inheritance chain
 * mirrors ZK's: {@code GenericEventListener} (whose public {@code onEvent} passes ZK's event
 * name check) ← {@code GenericComposer} ← {@code GenericAutowireComposer} ←
 * {@code GenericForwardComposer}; {@code SelectorComposer} is a separate root.
 */
final class ZkComposerStubs {

    private ZkComposerStubs() {
    }

    static void addTo(JavaCodeInsightTestFixture fixture) {
        // The light fixture's mock JDK does not resolve java.lang.String, so a String constant
        // would not evaluate without this stub (doc/testing-guide.md §3).
        fixture.addClass("package java.lang;\npublic final class String { }\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.event;\n" +
                "public class Event { }\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.event;\n" +
                "public interface EventListener { void onEvent(Event event) throws Exception; }\n");
        fixture.addClass(
                "package org.zkoss.zk.ui;\n" +
                "import org.zkoss.zk.ui.event.EventListener;\n" +
                "public interface Component {\n" +
                "    boolean addEventListener(String event, EventListener listener);\n" +
                "    boolean addForward(String orgEvent, Component target, String targetEvent);\n" +
                "}\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.util;\n" +
                "import org.zkoss.zk.ui.Component;\n" +
                "public interface Composer {\n" +
                "    void doAfterCompose(Component comp) throws Exception;\n" +
                "}\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.event;\n" +
                "public abstract class GenericEventListener implements EventListener {\n" +
                "    public void onEvent(Event event) throws Exception { }\n" +
                "}\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.util;\n" +
                "import org.zkoss.zk.ui.Component;\n" +
                "import org.zkoss.zk.ui.event.GenericEventListener;\n" +
                "public abstract class GenericComposer extends GenericEventListener\n" +
                "        implements Composer {\n" +
                "    public void doAfterCompose(Component comp) throws Exception { }\n" +
                "}\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.util;\n" +
                "public abstract class GenericAutowireComposer extends GenericComposer { }\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.util;\n" +
                "public abstract class GenericForwardComposer\n" +
                "        extends GenericAutowireComposer { }\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.select;\n" +
                "import org.zkoss.zk.ui.Component;\n" +
                "import org.zkoss.zk.ui.util.Composer;\n" +
                "public class SelectorComposer implements Composer {\n" +
                "    public void doAfterCompose(Component comp) throws Exception { }\n" +
                "}\n");
        fixture.addClass(
                "package org.zkoss.zk.ui.select.annotation;\n" +
                "public @interface Listen { String value(); }\n");
    }
}
