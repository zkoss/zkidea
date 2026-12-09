# Manual test project for WEB-INF/zk.xml in the preview (#81)

A minimal ZK `10.1.0-jakarta-Eval` web app whose `WEB-INF/zk.xml` sets three things that change
how a page looks. The Layout Preview must show `index.zul` the same way Jetty does. Like
`manual-test/`, it is a standalone Maven project and not part of the Gradle build; its
dependency block is copied from `manual-test/pom.xml`, plus the `sapphire` theme jar.

Open this folder as a project in the sandbox IDE (`./gradlew runIde`), let Maven import it, and
open `src/main/webapp/index.zul`. To compare with a real container:

```bash
cd manual-test-zkxml
mvn jetty:run
# then browse http://localhost:8080/zkxml-test/index.zul
```

## What to check

| Setting in `WEB-INF/zk.xml` | What the preview shows |
|---|---|
| `org.zkoss.theme.preferred` = `sapphire` | The window header and the button use the sapphire theme, not the default iceblue |
| `<theme-uri>/css/custom.css</theme-uri>` | A red dashed border around the second box |
| `<device-config><embed>` with a `<style>` | A yellow background on the third box |

Then edit `WEB-INF/zk.xml`, for example change `sapphire` to `iceblue`, and save. An open preview
does not follow the edit: saving `zk.xml` does not refresh it, and saving the `.zul` only reloads
the page from the launcher that is already running. Close the `index.zul` tab and open it again:
the plugin sees a changed `zk.xml`, starts a new launcher, and the theme follows the edit.
Break the file (delete a closing tag), close and reopen the tab, and the preview shows a yellow
notice bar at the top saying the file was ignored, while the page still renders.

Step-by-step manual test cases (M1–M8), in Traditional Chinese: `doc/zk-xml-preview-manual-test.md`.
