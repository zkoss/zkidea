# Manual test project for ZK 11

A minimal ZK `11.0.0-Beta` web app for manually checking the plugin's ZK 11 editor features in a
live IntelliJ IDE (e.g. the sandbox started by `./gradlew runIde`). Like `manual-test/`, it is a
standalone Maven project and not part of the Gradle build.

Open this folder as a project in the sandbox IDE and let Maven import it. To render the pages in a
browser instead:

```bash
cd manual-test-zk11
mvn jetty:run
# then browse http://localhost:8080/zk11-test/
```

## Fixture → issue map

| File | Issue | What to check |
|---|---|---|
| `src/main/webapp/index.zul` | #92, #96 | The 9 ZK 11 components (`avatar`, `avatargroup`, `badge`, `chip`, `breadcrumb`, `carousel`, `confirmpopup`, `daterangebox`, `codeeditor`) are completed and not reported; `codeeditor language` offers its values |
| `src/main/webapp/stubonly-descendants.zul` | #94 | Component names inside `stubonlyDescendants`: completion after a comma or space, a warning on an unknown or wrong-case name, a weak warning on a managed child, nothing on `*`, `null`, empty or EL |
| `src/main/webapp/index.zul` | #89 | Marble utility classes (`z-*`) in `sclass` |
| `src/main/webapp/no-xmlns.zul` | #96, #95 | Completion without an `xmlns` declaration; `ctrlKeys` on `borderlayout` |
| `src/main/webapp/vm-hint.zul` | #57 | Ctrl+Click on `vm` / `greeting` resolves through the `<!-- @init('...') -->` hint; Ctrl+Click on the class name inside the hint opens the class. This page is an editor fixture only: it fails at runtime because no `viewModel` argument is passed |
| `src/main/webapp/ctrlkeys.zul` | #95 | `ctrlKeys`: valid values show no warning, each invalid token is warned with its reason, Ctrl+Space after `#` lists the navigation keys. This page is an editor fixture only: its invalid values make ZK report errors at runtime |
| `src/main/webapp/utility-classes.zul` | #89 | Marble utility classes: Ctrl+Space in `sclass` lists the `z-*` classes with category and CSS, Ctrl+Q shows a class's CSS, selector and inputs, misspelled classes get a weak warning with a quick fix, other ZK and user classes do not |
| `src/main/webapp/theme.css` | #93 | Each old name is flagged "Renamed in ZK 11 to '...'" (AC-1, AC-2); "Replace with '...'" changes only that name (AC-4); "Fix all 'CSS variable renamed in ZK 11' problems in file" replaces them all, the one-line `.my-menu` rule included (AC-5); `--zk-button-border-radius` (AC-6) and the new names in `.my-menu-new` (AC-7) are not flagged |
| `src/main/webapp/renamed-css-variables.zul` | #93 | The old names in the first `div`'s `style` attribute and in the `<style>` content are flagged (AC-3) and "Fix all" replaces all of them (AC-5); the other `style` attributes, the `sclass` and the `label` value are not flagged. ZK 10 counterpart (AC-8): `manual-test/src/main/webapp/zk10-css-variables.css` |
| `src/main/webapp/custom-attributes.zul` | #65 | `<custom-attributes>` name completion in a ZK 11 module offers the `responsive` properties and `selectiveComponentUpdate`, which the ZK 10.1.0 `manual-test/` project does not |
| `src/main/webapp/WEB-INF/zk.xml` | #92, #96 | The `csp-*` elements under `<system-config>` are completed and not reported |
