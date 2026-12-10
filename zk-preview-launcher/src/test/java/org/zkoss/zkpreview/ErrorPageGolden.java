package org.zkoss.zkpreview;

/**
 * The error-card inputs whose output is stored under {@code src/test/resources/golden/}. The files
 * were written by the renderer as it stood before the #68 notice cards shared its page shell, so a
 * byte that changes there is a change to the error card itself.
 */
enum ErrorPageGolden {
    DIRECT_LINK {
        @Override
        String render() {
            return ErrorPageRenderer.render(
                    new RenderError(RenderPhase.COMPOSE, "Class not found: <b>com.example.Vm</b> & co",
                            "/cases/tree-mvvm.zul", 12, 4, "org.zkoss.zk.ui.UiException: boom\n\tat x.Y.z(Y.java:1)"),
                    "Plugin: ZKIdea 0.8.0\nIDE: IU-243", "<zk><label value='SOURCE'/></zk>");
        }
    },
    CLIPBOARD {
        @Override
        String render() {
            String huge = "<zk>\n" + "  <label value=\"SRC &amp; </script>\"/>\n".repeat(300) + "</zk>";
            return ErrorPageRenderer.render(
                    new RenderError(RenderPhase.PARSE, "bad", "/a.zul", null, null, "trace"),
                    "Plugin: ZKIdea 0.8.0", huge);
        }
    },
    NO_TRACE {
        @Override
        String render() {
            return ErrorPageRenderer.render(new RenderError(RenderPhase.UNKNOWN, "boom", null, null, null));
        }
    };

    abstract String render();

    String fileName() {
        return "error-page-" + name().toLowerCase(java.util.Locale.ROOT).replace('_', '-') + ".html";
    }
}
