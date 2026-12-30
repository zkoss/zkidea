# ZK IntelliJ IDEA Plugin - Feature & Implementation Overview

The ZK IntelliJ IDEA Plugin enhances the development experience for ZK applications within IntelliJ IDEA. It provides intelligent code completion, syntax validation, and seamless navigation for ZUL files and ZK configuration files.

This document maps each feature to its key implementation classes so that maintainers can quickly locate and understand the relevant code.

---

## 1. ZUL File Support (since 0.1.0)

### What it does
Treats `.zul` files as XML with ZK-specific enhancements: code completion for ZK components/attributes/events, real-time syntax validation against the ZUL XSD schema, and a custom file icon.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZulLanguage` | `lang/ZulLanguage.java` | Defines ZUL as a language extending `XMLLanguage`. Singleton `INSTANCE`. |
| `ZulFileType` | `lang/ZulFileType.java` | Registers the `.zul` file extension and associates it with `ZulLanguage`. |
| `ZulSchemaProvider` | `lang/ZulSchemaProvider.java` | Implements `StandardResourceProvider` to register the bundled `zul.xsd` under the `zul` shorthand and the remote schema URL. The namespace `http://www.zkoss.org/2005/zul` itself is deliberately not registered: `ZkLibrarySchemaProvider` resolves it per module. |
| `ZkDomElementDescriptorProvider` | `dom/ZkDomElementDescriptorProvider.java` | Implements `XmlElementDescriptorProvider`. Delegates to `ZkDomElementDescriptorHolder` to provide element descriptors for code completion and validation. |
| `ZkDomElementDescriptorHolder` | `dom/ZkDomElementDescriptorHolder.java` | Project-level service. Picks the schema a file uses (see "Which schema a file uses" below), caches the parsed `XmlNSDescriptorImpl` on the schema file, and provides element descriptors with default namespace support so ZUL files work without explicit `xmlns` declarations. |
| `ZkLibraryFileLocator` | `dom/ZkLibraryFileLocator.java` | Finds a file (`metainfo/xml/zul.xsd` / `zk.xsd`, or `org/zkoss/zul/Version.class` and the utility-class manifest for `ZkVersionDetector`) in the first library root of a module's classpath that has one. No index, so it works in dumb mode; cached per module until the project roots change. |
| `ZkVersionDetector` | `dom/ZkVersionDetector.java` | Public helper (issue #89-A) for features that apply only to ZK 11+ (#89 utility classes, #93 renamed CSS variables): `isZk11(Module)` / `isZk11(PsiElement)` and `findUtilityClassManifest(Module)`. A module is ZK 11+ when the major version in `<version-uid>` of its `zul` jar's `metainfo/zk/lang.xml` is 11 or more, so every 11.x build counts, FL builds without the manifest included. The `zul` jar is the first library root with `org/zkoss/zul/Version.class` (found through `ZkLibraryFileLocator`), since `zhtml` ships its own `lang.xml`. A missing jar, file or version is not ZK 11, nor is a declared but not yet downloaded jar. Cached per module until the project roots or that `lang.xml` change. `findUtilityClassManifest` still finds `web/zul/css/utility-classes.json` (shipped in `zul` jars from 11.0.0-Beta, missing from 11.0 FL builds before 2026-10-28). |
| `ZkLibrarySchemaProvider` | `dom/ZkLibrarySchemaProvider.java` | `XmlSchemaProvider` (dumb-aware) for the ZUL and `zk.xml` namespaces, applying the same rule wherever the platform resolves those namespaces itself: a declared `xmlns`, and a tag the module's schema does not know, which the schema's `xs:any` sends to the namespace. |
| `ZulDomUtil` | `dom/ZulDomUtil.java` | Utility class. `isZKFile()` detects ZUL/zk.xml/lang-addon.xml files by name/extension. `hasViewModel()` walks the XML tag tree to check for `viewModel` attribute presence. |
| `ZulIconProvider` | `lang/ZulIconProvider.java` | Implements `FileIconProvider`. Returns a custom ZUL icon for `.zul` files in the project tree. |
| `ZulIcons` | `lang/ZulIcons.java` | Loads the ZUL file icon from `lang/icons/zul.png`. |
| `ZulFileTypeRegistrar` | `project/ZulFileTypeRegistrar.java` | `ProjectActivity` that runs on startup. Works around IntelliJ bug [IJPL-39443](https://youtrack.jetbrains.com/issue/IJPL-39443) where the `*.zul → XML` file type association is lost after plugin reinstall. Checks and restores the association if missing. |

### Key resource
- `zkidea/src/main/resources/org/zkoss/zkidea/lang/resources/zul.xsd` — The ZUL schema definition. The bundled copy is the ZK 11.0.0 schema. It is the fallback only: a module with a ZK jar uses that jar's schema.

### Which schema a file uses (since 2.0.0, issue #96)
For a `.zul` file (and likewise `zk.xml`, see section 2), in this order:
1. **The module's ZK jar.** The `metainfo/xml/zul.xsd` of the first library on the file's module classpath that has one, in classpath order (every `zul-*.jar` ships the schema of its own version). Detection is by the entry, not by the jar name or version, so `FL`, `Eval`, `jakarta` and `SNAPSHOT` builds need no special case. Two modules on different ZK versions each get their own schema.
2. **Fallback**, when the file is outside any module or its module has no such jar (none on the classpath, or declared but not downloaded yet): the `ExternalResourceManager` location of `https://www.zkoss.org/2005/zul/zul.xsd` (the copy downloaded at startup, see section 7), then the copy bundled in the plugin.

The same rule applies with or without `xmlns="http://www.zkoss.org/2005/zul"`. Without an `xmlns`, no unknown tag is reported at all (the schema's `xs:any namespace="##other"` admits every no-namespace tag), so a component the module's ZK version lacks is simply not offered and gets no attribute completion; with the `xmlns`, it is reported as "not allowed here".

Caching: the library lookup is cached per module until the project roots change (dependency change, re-import, jar download), so the next completion after such a change uses the new schema without a restart. The parsed schema is cached on the schema file, so editing a `.zul` file does not parse it again and modules sharing a jar share one parsed schema.

### How it works
1. `plugin.xml` registers `<fileType name="XML" extensions="zul"/>`, telling IntelliJ to treat `.zul` as XML.
2. `ZkDomElementDescriptorProvider` → `ZkDomElementDescriptorHolder` provides element descriptors from the schema chosen above, with a default namespace, enabling code completion without `xmlns` attributes.
3. `ZkLibrarySchemaProvider` resolves the ZUL namespace to the same schema when the platform looks the namespace up itself.
4. `ZulFileTypeRegistrar` ensures the file type association survives plugin reinstalls.

### Component names in `stubonlyDescendants` (since 2.0.0, issue #94)
ZK 11's `stubonlyDescendants` takes a list of case-sensitive ZUL component names, separated by commas or spaces. A misspelled name is not a runtime error: it just matches nothing.

- **Completion.** Inside the value, the item under the caret (the text after the last comma or space) is completed with the element names of the schema the file uses (see "Which schema a file uses" above), so the candidates follow the module's ZK version. Names already in the list are not offered again. `*` is offered only while the list is empty.
- **Checking.** Each name not in that schema gets a warning, `Unknown ZUL component name '<name>'`. A managed child (`row`, `listitem`, `treeitem`, `tab`, `comboitem`) gets a weak warning, because the documentation advises against them. `*`, `null`, an empty value, a binding (`@...`) and EL (`${...}`) are not checked.
- Candidates are every element the schema declares, so non-component elements such as `zscript` or `template` are accepted too.

| Class | Path | Role |
|-------|------|------|
| `StubonlyDescendantsValue` | `dom/StubonlyDescendantsValue.java` | Splits the value into names with their ranges, and defines the skip rules, the managed-children set and which attribute values both features apply to. The only place that knows the list syntax. |
| `ZkDomElementDescriptorHolder` | `dom/ZkDomElementDescriptorHolder.java` | Supplies the element names of the file's ZUL schema. |
| `StubonlyDescendantsCompletionContributor` | `completion/StubonlyDescendantsCompletionContributor.java` | Completion of the current item. |
| `StubonlyDescendantsAnnotator` | `lang/StubonlyDescendantsAnnotator.java` | The warnings and weak warnings. |

Tests: `StubonlyDescendantsTest` (fixture tests, including a module whose ZK jar has an older schema). Manual check: `manual-test-zk11/src/main/webapp/stubonly-descendants.zul`.

---

## 2. ZK Configuration File Support (since 0.4.0)

### What it does
Provides code completion and validation for `zk.xml` and `lang-addon.xml` configuration files. Works by filename or by XML namespace.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZkConfigSchemaProvider` | `lang/ZkConfigSchemaProvider.java` | Registers the bundled `zk.xsd` under the `zk` shorthand and the remote schema URL. The namespace `http://www.zkoss.org/2005/zk/config` itself is resolved per module by `ZkLibrarySchemaProvider`. |
| `LangAddonSchemaProvider` | `lang/LangAddonSchemaProvider.java` | Registers the `lang-addon.xsd` schema for namespace `http://www.zkoss.org/2005/zk/lang-addon`. |
| `ZkXmlValidationAnnotator` | `lang/ZkXmlValidationAnnotator.java` | Custom `Annotator` for `lang-addon.xml`. Checks that the `<language-addon>` root element contains required child elements (`<addon-name>`, `<language-name>`) and reports errors if missing. |
| `ZkDomElementDescriptorHolder` | `dom/ZkDomElementDescriptorHolder.java` | Picks and caches the schema for all three file kinds via the `FileKind` enum (`ZUL_FILE`, `ZK_CONFIG_FILE`, `LANG_ADDON_FILE`). |
| `ZulDomUtil` | `dom/ZulDomUtil.java` | `isZkConfigFile()` matches files named `zk.xml`. `isLangAddonFile()` matches files named `lang-addon.xml`. |

### Key resources
- `zkidea/src/main/resources/org/zkoss/zkidea/lang/resources/zk.xsd` — The ZK 11.0.0 `zk.xml` schema (including the `csp-*` elements); never updated at runtime. Fallback only: `zk.xml` follows the `metainfo/xml/zk.xsd` of the module's ZK jar by the same rule as `.zul` files (section 1, "Which schema a file uses").
- `zkidea/src/main/resources/org/zkoss/zkidea/lang/resources/lang-addon.xsd` — Always used for `lang-addon.xml`; ZK jars are not consulted.

### How it works
1. `plugin.xml` registers `<fileType name="XML" patterns="zk.xml"/>` and `<fileType name="XML" patterns="lang-addon.xml"/>`.
2. Each `SchemaProvider` registers its XSD with IntelliJ's resource system.
3. `ZkDomElementDescriptorHolder.getFileKind()` detects the file type; the holder then loads the module's jar schema or the fallback (`zk.xml`), or the bundled `lang-addon.xsd`.
4. `ZkXmlValidationAnnotator` adds extra structural validation for `lang-addon.xml` beyond what XSD provides.

---

## 3. MVVM Annotation Completion (since 0.1.2)

### What it does
Provides code completion for ZK MVVM data binding annotations (`@init`, `@load`, `@bind`, `@save`, `@command`, `@global-command`, `@ref`, `@converter`, `@validator`, `@template`) inside ZUL attribute values. Also auto-triggers the completion popup when the user types `@`.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `MVVMAnnotationCompletionProvider` | `completion/MVVMAnnotationCompletionProvider.java` | Extends `CompletionContributor`. Activates only for ZK files that have a `viewModel` attribute in an ancestor tag. Context-aware: offers `@id`/`@init` for the `viewModel` attribute, `@command`/`@global-command` for event attributes (`on*`), and the full set of data binding annotations for other attributes. Only unprefixed attributes of a ZUL tag get them: `ZulDomUtil.isZulTag` accepts an empty namespace, the ZUL namespace or its `zul` shorthand. |
| `ZulTypedHandler` | `editorActions/ZulTypedHandler.java` | Extends `CompletionAutoPopupHandler`. Intercepts the `@` character and triggers `AutoPopupController.scheduleAutoPopup()` to show the completion popup immediately. |
| `ZulDomUtil` | `dom/ZulDomUtil.java` | `hasViewModel()` walks up the XML tree to determine if the current element is inside a component with a `viewModel` attribute, which is the precondition for MVVM annotations. |

### How it works
1. User types inside a ZUL attribute value (e.g., `viewModel="..."` or `value="..."`).
2. `MVVMAnnotationCompletionProvider.fillCompletionVariants()` checks: is it a ZK file? Does an ancestor have `viewModel`? Is the attribute unprefixed and on a ZUL tag (`ZulDomUtil.isZulTag`)?
3. Based on the attribute name, it offers the appropriate subset of annotations.
4. `ZulTypedHandler` ensures the popup appears immediately when `@` is typed.

---

## 4. Class Navigation / Go to Declaration (since 0.1.0)

### What it does
Enables Ctrl+Click (Go to Declaration) on Java class references in ZUL files — for example, on ViewModel class names or component class references — to navigate directly to the Java source.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `GotoJavaClassHandler` | `actions/GotoJavaClassHandler.java` | Implements `GotoDeclarationHandler`. Uses `JavaClassReferenceCompletionContributor.findJavaClassReference()` to resolve the class reference at the cursor position. Matches the canonical text against lookup variants to find the best `PsiElement` target. |

### How it works
1. Registered in `plugin.xml` as `<gotoDeclarationHandler>` with `order="first"`.
2. When the user Ctrl+Clicks on a class reference in a ZUL file, IntelliJ calls `getGotoDeclarationTargets()`.
3. The handler resolves `JavaClassReference` at the offset and returns the matching `PsiElement` for navigation.

---

## 5. Open in Browser (since 0.1.6)

### What it does
Generates the correct URL for the "Open in Browser" action on ZUL files. Automatically detects the server port and context path from Maven Jetty plugin configuration.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `WebBrowserUrlProvider` | `editorActions/WebBrowserUrlProvider.java` | Extends IntelliJ's `WebBrowserUrlProvider`. For Maven projects, it parses the `pom.xml` to find Jetty plugin configuration (supports `org.eclipse.jetty`, `org.mortbay.jetty` plugin variants). Extracts context path and port, then constructs a `localhost` URL. Also reads a system property set by `MavenRunnerPatcher` for dynamic ports. |
| `MavenRunnerPatcher` | `editorActions/MavenRunnerPatcher.java` | Extends `JavaProgramPatcher`. Intercepts Maven run configurations and captures the `-Djetty.port=` parameter. Stores the port as a system property (`org.zkoss.zkidea.jetty.port.<projectName>`) so `WebBrowserUrlProvider` can use it. |

### How it works
1. User right-clicks a ZUL file → "Open in Browser".
2. `WebBrowserUrlProvider.getUrl()` checks if it's a Maven project, finds the Jetty plugin config, and builds the URL.
3. If a Maven run has been launched, `MavenRunnerPatcher` has already captured the Jetty port into a system property, which `WebBrowserUrlProvider` reads.

---

## 6. ZK Maven Archetypes / Project Creation (since 0.1.3)

### What it does
Provides ZK Maven archetype templates in IntelliJ's "New Project" wizard, enabling quick creation of ZK projects with the correct structure.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZKMavenArchetypesProvider` | `maven/ZKMavenArchetypesProvider.java` | Implements `MavenArchetypesProvider`. Parses the local `archetype-catalog.xml` file to provide a list of `MavenArchetype` objects (groupId, artifactId, version, description) to IntelliJ's Maven integration. |
| `ZKProjectsManager` | `project/ZKProjectsManager.java` | `StartupActivity.DumbAware`. On project open, downloads the latest `archetype-catalog.xml` from `http://mavensync.zkoss.org/maven2/archetype-catalog.xml` and saves it locally. Also updates `zul.xsd` if a newer version is available. Runs once per IDE session. |
| `ZKPathManager` | `project/ZKPathManager.java` | Utility. Provides paths for plugin temp storage (`getPluginTempPath()`) and resource extraction (`getPluginResourcePath()`). Resources are stored under `<IntelliJ plugins dir>/zkidea/classes/`. |

### Key resource
- `zkidea/src/main/resources/org/zkoss/zkidea/lang/resources/archetype-catalog.xml` — Bundled archetype catalog (updated from remote on startup).

### How it works
1. `plugin.xml` registers `ZKMavenArchetypesProvider` under `org.jetbrains.idea.maven` extension namespace.
2. On startup, `ZKProjectsManager` copies the bundled `archetype-catalog.xml` to the plugin temp directory and then downloads the latest version from the remote Maven repository.
3. When a user creates a new Maven project, IntelliJ calls `ZKMavenArchetypesProvider.getArchetypes()`, which parses the local catalog file.

---

## 7. ZK Schema Auto-Update (since 0.1.2)

### What it does
Automatically downloads the latest `zul.xsd` schema from `https://www.zkoss.org/2005/zul/zul.xsd` and updates the local copy if the remote version is newer. Since 2.0.0 (issue #96) this copy only refreshes the **fallback** schema: a `.zul` file whose module has a ZK jar uses that jar's schema, and the downloaded copy never overrides it.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZKProjectsManager` | `project/ZKProjectsManager.java` | `updateZulSchema()` downloads the remote XSD, compares schema versions (from the `version` attribute on `<xs:schema>`), and replaces the local copy if the remote is newer. Sets the file's last-modified time 7 days in the future to throttle re-downloads. Registers the schema URL with `ExternalResourceManager`. |

---

## 8. News Notifications (since 0.1.13, refined in 0.2.0)

### What it does
Fetches ZK framework news from `zkoss.org` and shows them as IDE notifications. Shows new or updated news, and re-shows the same news every 7 days.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZKNews` | `newsNotification/ZKNews.java` | Implements `ProjectActivity` (non-blocking). On project open, fetches news from `https://www.zkoss.org?ide=in&fetch=true` using JSoup with a 5-second timeout. Caches news content and timestamp in a `zkNews.properties` file. Shows a sticky balloon notification with a "Visit zkoss.org" action link. |

### How it works
1. Registered in `plugin.xml` as `<postStartupActivity>`.
2. `execute()` is called asynchronously on a background thread.
3. `shouldShowNotification()` checks: first run? new content? or 7+ days since last shown?
4. Uses the `"news notification"` notification group (configured as `STICKY_BALLOON` in `plugin.xml`).

---

## 9. Feedback Menu (since 0.4.0)

### What it does
Adds a "ZK Feedback" submenu under Help with links to customer support, documentation, bug reporting, and news.

### Key classes

| Class | Path | URL |
|-------|------|-----|
| `CustomerSupportAction` | `feedback/CustomerSupportAction.java` | `https://potix.freshdesk.com/` |
| `DocumentationAction` | `feedback/DocumentationAction.java` | `https://docs.zkoss.org/zk_dev_ref/` |
| `ReportBugAction` | `feedback/ReportBugAction.java` | `https://tracker.zkoss.org/` |
| `NewsAction` | `feedback/NewsAction.java` | `https://www.zkoss.org/news/` |

All four are `DumbAwareAction` subclasses that simply open a URL in the browser via `BrowserUtil.browse()`.

### Registration
Defined in `plugin.xml` as an action group `ZK_Feedback_Group` added to `HelpMenu` after `HelpTopics`.

### Marketplace exception reporting (since 2.0.0, issue #76)
Exceptions and freezes attributed to this plugin can be reported to JetBrains Marketplace,
where they appear under the **Exceptions** and **Freezes** tabs of the plugin's Marketplace page.
It uses the platform's own `com.intellij.diagnostic.JetBrainsMarketplaceErrorReportSubmitter`,
registered as an `errorHandler` extension in `plugin.xml`; the plugin has no Java class for it.
Users see each report in the IDE error dialog and choose whether to send it, unless they have
enabled automatic error reporting to JetBrains, in which case reports are sent without asking.
Locked by `MarketplaceErrorHandlerTest`; manual check in
[marketplace-exception-reporting-manual-test.md](marketplace-exception-reporting-manual-test.md).

---

## 10. Layout Preview (since 1.0.0)

> **Naming.** User-facing copy calls this feature **"Layout Preview"**, never
> "live preview"/"live app preview" — it renders how a page *lays out*, not a running
> application. See `doc/zul_preview_product_positioning.md` §2.
>
> Companion docs: the **user guide** is [zul-preview-feature.md](zul-preview-feature.md);
> the **engineering contract**, the itemized limitations and the still-open review
> findings are in [zul_preview_spec.md](zul_preview_spec.md); why the renderer runs with
> **no servlet container** — the options evaluated and the reasons each was rejected — is in
> [preview-launcher-architecture.md](preview-launcher-architecture.md).

### What it does
Adds a side-by-side **Layout Preview** to the ZUL editor (Markdown-editor style): the
left pane is the normal text editor, the right pane renders the actual HTML ZK's own
engine would produce, refreshed on save. Rendering never instantiates the project's own
ViewModels, Composers or converters — it is a **first-paint-only** layout
view: bound values render as dimmed placeholders (the binding expression text) rather than
their real values, and model-bound grids/listboxes/trees get synthesized placeholder rows
so they keep their real geometry.
Rendering happens in a helper JVM, spawned and owned by the plugin, that drives the
project's own ZK jars directly (not a bundled copy) via a small standalone "rendering
core" module (`zk-preview-launcher`) that has zero IntelliJ dependencies and is
independently runnable as a CLI.

### Key classes — plugin side (`preview` package, `zkidea/src/main/java/org/zkoss/zkidea/preview/`)

| Class | Role |
|-------|------|
| `ZulPreviewFileEditorProvider` | `FileEditorProvider`. `accept()` matches any file whose extension is `.zul` (cheap, PSI-free — never fires for `zk.xml`/`lang-addon.xml`, which share the same built-in XML `FileType`). `createEditor()` wraps IntelliJ's normal `PsiAwareTextEditorProvider` text editor and a `ZulPreviewFileEditor` in a `TextEditorWithPreview` split. `getPolicy()` returns `HIDE_DEFAULT_EDITOR` so the split replaces the plain XML editor for `.zul` files. |
| `ZulPreviewFileEditor` | The preview half of the split. Gated on `JcefAvailability.probe()`: if JCEF is unavailable it shows the diagnosis plus an "open in external browser" link instead of a browser. Otherwise asks `ZulPreviewServerService` to prepare a preview target, then points a `PreviewBrowser` (built by a `PreviewBrowserFactory`, JCEF by default, a stand-in in tests) at `http://localhost:<port><requestPath>`; if building it throws anyway, that becomes an `INITIALIZATION_FAILED` card rather than a pane stuck on "Starting ZK preview server…". **Names no JCEF type** — see `PreviewBrowser`/`JcefPreviewBrowser` and issue #66. A `MergingUpdateQueue`-debounced `BulkFileListener` reloads the browser on VFS content-change events (i.e. after save — unsaved in-editor changes do not refresh). The same listener follows the configuration files the launcher reads once at startup, whose paths arrive on `PreviewResult`: the docroot's `WEB-INF/zk.xml` (#81) and each classpath directory's `metainfo/zk/zk.xml`, `config.xml` and `lang-addon.xml` (#120). A write, create, delete, rename, move or copy of one of them or of a directory above it (`touchesFile`, pure) prepares the preview again, and so does every build the IDE runs, the build before a run/debug/test configuration included (`ProjectTaskListener.finished`, subscribed on the same disposable connection), since a build need not refresh the VFS under its output roots; a pane that has not prepared yet ignores builds (#73); a pane whose launcher the service stopped prepares again too (`PreviewServerStoppedListener.TOPIC`, which names the stopped launcher's port); a new URL (a new launcher) is loaded into the existing browser via `PreviewBrowser.load`, the same URL reloads, and only the newest request's outcome is shown. An `onBeforeBrowse` handler keeps non-loopback http(s) navigation out of the pane and hands it to the external browser. All child resources (browser, listener, refresh queue) are parented to `this` via `Disposer.register`, so `Disposer.dispose(this)` (fired when the editor tab closes) tears them down automatically. On a successful render it pins the hint banner (see `LayoutPreviewHint`) above the browser. The browser is built via `JBCefBrowser.createBuilder()` with `setEnableOpenDevToolsMenuItem(true)`, so the pane's context menu offers **Open DevTools** — the only in-IDE way to see a JS error or a failed `/zkau/web/*` fetch behind a blank render. `showRenderedHtml` opens a `getSource()` dump (see `PreviewContextMenu`) as a read-only `LightVirtualFile` editor tab, closing the previous dump first; the EDT hop from CEF's visitor thread happens here, not in the handler. |
| `PreviewContextMenu` | `CefContextMenuHandlerAdapter` giving the pane a working "show me the source" entry. CEF's own **View Source** item is dead in an embedded browser — the command is handled natively inside CEF and routes into Chromium's open-in-a-new-tab path, and a `JBCefBrowser` in an editor split has no tab to open into, so it silently does nothing; there is no Java-side hook to repair it. So `customize()` removes `MENU_ID_VIEW_SOURCE` and adds **View Rendered HTML** at `MENU_ID_USER_FIRST` (**not** `MENU_ID_USER_LAST` — IntelliJ's own `DefaultCefContextMenuHandler`, which shares this browser's `JBCefClient`, claims that id for *Open DevTools*, so reusing it would silently shadow DevTools). The command calls `CefBrowser.getSource`, which yields the **live DOM markup** rather than the response bytes — the distinction that matters for ZK, whose response is a `zkmx([...])` bootstrap the client engine expands into DOM, so only the DOM answers "is my component rendered but hidden?". Every other command id returns `false` so CEF's own items and IntelliJ's DevTools item still fire. Menu surgery and command routing are pure and unit-tested; display is the caller's job. |
| `ZulPreviewServerService` | Project-level `Disposable` service that owns the helper JVMs. `preparePreview()` resolves the previewed file's module classpath and docroot off the EDT (`ReadAction.nonBlocking`, both outcomes routed through the `wireResolveOutcome` seam so a resolve failure ends in an error card rather than a pane stuck on "loading"), then looks up or starts a `ManagedPreviewServer` through `serverFor`, keyed by a `ServerKey` record (docroot, classpath entries and their signature, fingerprint of the `configFiles`: `WEB-INF/zk.xml` plus `metainfo/zk/{zk,config,lang-addon}.xml` under each directory of the launcher classpath, `classpathConfigFiles`, pure) — **one helper JVM per distinct key**, shared across every open preview tab that resolves to it, kept alive while an open pane uses it: each pane's newest prepare binds it to its server, in the same lock hold that finds or registers the server, and every server no pane uses (the pane moved to another key, or the prepare ended without a server through `endWithoutServer`: no ZK jars or a resolve failure, or every launcher start saw its files change) is stopped (spec L-8). A server whose last tab closed (`release`), or that a prepare got after its tab closed, lingers instead: it stays registered and reusable, the unused-stop skips it, and a timer stops it after `IDLE_SERVER_GRACE` (30 s: IntelliJ disposes and recreates the editor for a single-click preview tab or a tab dragged to another split, and the new pane reuses the JVM) unless a pane uses it by then; a server an older prepare of an open pane got is still stopped at once. Each linger has its own timer object, so a stale timer does nothing; a pane that uses the server again, a stop, or `dispose()` cancels the pending timer, which would otherwise hold the project. The timer runs on a scheduler passed to a package-private constructor, which returns the cancel handle, so tests run it by hand. The launcher reads those files once at startup, so when `serverFor` starts a server for a new key, it stops the server of the same docroot and classpath entries whose files or entries have since changed (idempotent when several panes re-prepare at once), and once its lock is released publishes each stopped server's port on `PreviewServerStoppedListener.TOPIC`; a classpath that gained or lost an entry does not stop the old server by itself (spec L-8); an unchanged key reuses the running server. The classpath is read (stats of every entry) before the service lock, and again after a start; the lock covers only reading those files and the server map: the launcher starts outside it, so `dispose()` on the EDT never waits for a spawn, and a caller that lost a race for the same key destroys its own server. Process creation runs on the pooled executor, not the EDT, and is wrapped by the `startGuarded` seam so any throw becomes a failed server (not a lost callback). `reportArguments(...)` passes the render-target facts to the launcher as `--report-*`. `dispose()` kills every server this service started (no orphan JVMs left on project close); `serverFor` starts nothing after it and destroys a server that was still starting. |
| `ManagedPreviewServer` | Owns one spawned `zk-preview-launcher` process via IntelliJ's `KillableProcessHandler`. Parses the `PREVIEW_PORT=<n>` line the launcher prints on stdout once its HTTP server is up; keeps a **bounded** stderr tail (trimmed on append) for the "died before reporting a port" message; `destroy()` kills the OS process. Has no dependency on `Project`/platform APIs so its start/kill contract can be unit-tested with a lightweight stand-in process. |
| `DocrootResolver` | Pure logic: resolves the `--webapp` docroot **and reports which rule matched** (`Layout` enum → `WAR_WEBAPP` / `SPRING_BOOT_CLASSPATH` / `CONTENT_ROOT` / `FILE_PARENT`, used in failure reports). The `WEB-INF`/`webapp` ancestor scan is clipped to the module's content roots so an unrelated ancestor named `webapp` can't hijack it; a file under `<resource-root>/web/` resolves to the classpath `web` root (Spring Boot jar layout); otherwise nearest content root, then the file's own parent. |
| `ZkClasspathFilter` | Pure logic over a module's resolved runtime classpath. `detectZkPresence` classifies `PRESENT` / `NONE` / `DECLARED_BUT_MISSING` (ZK named on the classpath but absent from disk — a wiped repo cache) so the pane's message can differ; `isZkJar` recognizes ZK and ZK-addon artifact-name prefixes (`zkcharts-`, `keikai-`, …). `filterLibraryJars` keeps every non-directory, existing-regular-file classpath entry regardless of name (ZK's own transitive deps like `slf4j-api` aren't ZK-prefixed); `filterOutputDirectories` keeps the existing *directories* of a production-only enumeration — the compiled-output roots, so a `<zscript>`/`use="…"`/EL function naming one of the project's own classes resolves; `filterResourceRoots` keeps the source-side resource roots for `~./` pages. `ZulPreviewServerService.launcherClasspath` concatenates the three, in that order, into the launcher's `--classpath`. `classpathSummary` renders the ZK-jar line for a failure report (file names only, capped). Also computes a stable SHA-256 `signature()` over a jar set (path+size+mtime) so `ZulPreviewServerService` can tell whether an existing helper JVM can be reused. |
| `PreviewResult` | Outcome of `preparePreview()`: `READY` (port + request path), `NO_ZK_JARS` (module has no ZK dependency), `STALE_CLASSPATH` (declared but not on disk → "re-import"), or `ERROR` (carries the root-cause message). Once the target resolved, it also carries the report environment and the configuration files the pane follows (`getConfigFiles`, VFS form: `WEB-INF/zk.xml` and each classpath directory's `metainfo/zk` files, existing or not). |
| `LayoutPreviewHint` | In-pane hint copy + dismissal state. Holds the canonical banner text ("binding values are placeholders — your ViewModel doesn't run here") and an application-wide dismissed flag (`PropertiesComponent`), so `ZulPreviewFileEditor` shows a dismissible `EditorNotificationPanel` above the render until the user clicks "Got it" once. |
| `PreviewBrowser` / `JcefPreviewBrowser` | The embedded browser behind a JCEF-free seam, and its only implementation. `JcefPreviewBrowser` is the single class in the package that names `org.cef.*` / `com.intellij.ui.jcef.*`: it builds the `JBCefBrowser` (with `setEnableOpenDevToolsMenuItem(true)`, so the context menu offers **Open DevTools** — the only in-IDE way to see a JS error or a failed `/zkau/web/*` fetch behind a blank render), installs the `onBeforeBrowse` handler that keeps non-loopback http(s) navigation out of the pane, and installs `PreviewContextMenu` (hopping to the EDT before handing the `getSource()` dump back). Reached only via `JcefPreviewBrowser.create`, whose declared return type is `PreviewBrowser` — an `invokestatic` loads nothing at verification time, so the editor stays linkable where JCEF is absent. Disposed by the editor (`Disposer.register(editor, browser)`), which in turn disposes the `JBCefBrowser`. |
| `JcefAvailability` | Diagnosis of *why* the embedded browser is unavailable, each with the remedy shown on the card — `BOOT_JDK_NO_JCEF` (boot runtime isn't a JetBrains Runtime), `JCEF_PLUGIN_UNAVAILABLE` (2026.2+: the bundled **Web Browser (JCEF)** plugin is disabled or missing, so the classes aren't on our classloader — issue #66), `REGISTRY_DISABLED` (`ide.browser.jcef.enabled` off), `INITIALIZATION_FAILED` (JCEF is there but the browser wouldn't start; carries the failure), `INCOMPATIBLE` (catch-all). `diagnose(classesLoadable, registryEnabled, vendor)` is pure and unit-tested; `probe()` is the live call. `probe()` keys "classes missing" on `NoClassDefFoundError` specifically — `ExceptionInInitializerError` is a `LinkageError` too, and blaming the plugin for it would send the user to a setting that is already correct. |
| `PreviewIssueReporter` | Builds and opens the prefilled GitHub new-issue for every "cannot display preview" card: `issueUrl`/`body`/`renderEnvironment` are pure and unit-tested, the environment probe is a thin platform wrapper. The body is capped on its **encoded** length so dense markup can't silently break the link. Nothing is posted automatically — the user reviews and submits on GitHub. |
| `BuildSystemDetector` | One line of a failure report: the build tool that imported the module (`Maven` / `Gradle` / `none`), read from `ExternalSystemModulePropertyManager.getExternalSystemId()`. Pure `label(String)` + a thin `detect(Module)` wrapper. |

### Key classes — rendering core (`zk-preview-launcher` module)

The core is a **separate Gradle subproject** (`zk-preview-launcher/`), deliberately
free of any `com.intellij.*` import, so it is independently callable:
```
java -jar zk-preview-launcher.jar (--classpath <os-separated jars> | --classpath-file <file>) \
     --webapp <docroot> --port <n> [--parent-pid <pid>] [--isolation on|off] [--controller-timeout <s>] \
     [--report-plugin <s> --report-ide <s> --report-build <s> --report-layout <s> --report-zkjars <s>]
```
It prints `PREVIEW_PORT=<n>` to stdout once its HTTP server is bound (port `0` picks an
ephemeral port), then blocks until killed. `ZulPreviewServerService` spawns exactly this
CLI as a subprocess; `zkidea/build.gradle`'s `prepareSandbox`/`buildPlugin` tasks bundle the
built jar into the plugin distribution at `<plugin>/lib/zk-preview-launcher.jar`.

| Class | Path (relative to `zk-preview-launcher/src/`) | Role |
|-------|------|------|
| `Main` | `main/java/.../Main.java` | CLI entry point: prints `--help`, or has `CommandLine` parse the flags (strictly: a usage error exits `2` with the usage and `error: <reason>` on stderr), builds a `RenderEngine`, starts a `PreviewHttpServer`, prints the port line. Any failure from reading the classpath through starting the server closes the engine if one was built, prints the stack trace and a last `error: <reason>` line on stderr (the failure's class and the first line of its message, so a multi-line ZK message cannot push the reason off the last line) and calls `System.exit(1)`, because booting ZK from the EE evaluation jars leaves non-daemon threads that would otherwise keep the JVM alive (#139). `reportEnv(...)` assembles the environment block the error page's GitHub report carries, filling in the render JVM's OS/JDK and the detected servlet variant. |
| `PreviewHttpServer` | `main/java/.../PreviewHttpServer.java` | A plain JDK `com.sun.net.httpserver.HttpServer` (no servlet container, no Jetty) bound to loopback and dispatching on a fixed 8-thread daemon pool (so one hung render can't freeze the other tabs sharing the JVM), bridging plain HTTP to the mock servlet environment: `GET *.zul` → page render (on failure, a formatted HTML error page via `ErrorPageRenderer`, **not** raw JSON), `GET /zkau/web/*` → extendlet-processed resource (JS/CSS), `POST /zkau` → a server event processed by ZK for a page rendered with `--isolation off` (FR-34), otherwise an empty AU response. `GET *.zul?listeners=json` → the same render answered with the page's event listeners as JSON, for agents without an IDE (schema in `zk-preview-launcher/README.md`). |
| `ListenerCollector` and its parts | `hooks/java/.../hooks/` | Builds the `?listeners=json` listing from the rendered component tree, reached by reflection from `AbstractRenderEngine.renderOnce` after the render (a desktop in, a JSON string out). `DeclaredListeners` (S1–S3, S8), `ComposerListeners` (S4–S6b, rebuilt from the composer's class files the way ZK wires them), `CodeListeners` (S7, listener objects nothing declared). Composer/ViewModel classes are read as bytes by `ClassFactsReader` (ASM, relocated into `zkpreview-hooks.jar`) and never loaded; ZK state read by reflection goes through `ZkInternals` (forwards through the getters ZK 10 made public, private fields only on a ZK without them), which degrades a source to `undetermined` when a ZK version lacks it. |
| `ErrorPageRenderer` | `main/java/.../ErrorPageRenderer.java` | Turns a `RenderError` into a self-contained, theme-aware, HTML-escaped error page shown in the preview pane when a `.zul` fails to render (L-10): phase + message + `file:line`, a collapsed "Show full stack trace" `<details>`, and a prefilled "Report on GitHub" link (error + `--report-*` env + the failing `.zul` source, all budgeted/URL-encoded). The structured `RenderError`/`toJson()` contract is unchanged — this only replaces the browser-facing bytes. |
| `RenderEngineFactory` / `RenderEngine` | `main/java/.../RenderEngineFactory.java`, `RenderEngine.java` | Picks the servlet-API variant (via `VariantDetector`) and constructs the matching `JavaxRenderEngine` or `JakartaRenderEngine`. |
| `VariantDetector` | `main/java/.../VariantDetector.java` | Detects javax vs. jakarta by scanning the resolved `DHtmlLayoutServlet.class` bytecode for which servlet package it references (no reflection/loading needed) — tries the canonically-named `zk-<version>.jar` first so an unrelated same-path class elsewhere on a wide classpath can't win by list position. |
| `AbstractRenderEngine` | `main/java/.../AbstractRenderEngine.java` | **Template Method** base holding the whole drive logic once — classloader isolation and TCCL save/restore, servlet bootstrap by reflection, the render/resource service calls (each with a *fresh* session, except a controllers-on page kept live for server events in `LiveDesktops`), the AU dispatch and its empty fallback, and the `resourceOutcome`/`resourceFailure` diagnostic seams that log a `[zk-preview]` stderr line naming the path when an asset fetch fails. It also points ZK's `org.zkoss.zk.config.path` at the isolation hooks before bootstrap and, after it, refuses to start unless ZK registered the hooks' `PreviewUiFactory` (#81). Exposes nine `protected` seams for the parts whose types are tied to a servlet namespace. |
| `JavaxRenderEngine` / `JakartaRenderEngine` | `main/java/.../javax/`, `.../jakarta/` | Thin subclasses: the nine seam overrides that construct the namespace's mocks and supply the `Class` literals reflection needs. Kept as distinct types so `RenderEngineFactory` and the isolation tests can identify the variant. |
| `mockcore/*Core` + `javax|jakarta/mock/*` | `main/java/.../mockcore/`, `.../{javax,jakarta}/mock/` | **Bridge**: every servlet-agnostic piece of state and behavior (path-traversal containment, the two configuration files ZK reads at bootstrap (the filtered `/WEB-INF/zk.xml` and the isolation hooks at `ISOLATION_HOOKS_PATH`), header lowercasing, response capture, session attributes) lives once in a JDK-only `*Core` class; each per-namespace mock is a thin adapter `extends *Core implements <servlet interface>`, implementing only the methods whose signature actually mentions a `javax`/`jakarta` type. `MockServletOutputStream` is the one mock with no shared core — it `extends` the per-namespace abstract class. |
| `ProjectZkXmlOverlay` | `main/java/.../mockcore/ProjectZkXmlOverlay.java` | Pure function (#81) that builds the `/WEB-INF/zk.xml` ZK sees: only the allow-listed, rendering-only settings of the project's own `<docroot>/WEB-INF/zk.xml` (`theme-uri`, `disable-theme-uri`, `device-type` + `embed`, `data-handler`, `label-location`, and library properties from a key table plus the `*.mold` suffix). The isolation hooks are not in it: ZK reads the bundled `/preview/zk.xml` afterwards through `org.zkoss.zk.config.path`, in a separate parse, so they win and a project file ZK rejects cannot take them along. Everything that names a class, `<system-property>` and the freshness keys are dropped; label locations must stay inside the docroot. Fails closed: an unparseable file or one that is not XML 1.0 is ignored, and an element in a shape ZK's `ConfigParser` rejects (which would make ZK skip the rest of the project's settings) is dropped; both are reported. The file is parsed from its bytes, so a byte order mark or declared encoding works. `MockServletContextCore` reads the file, writes the kept settings to a temp file and serves its URL; the report reaches the page (rendered or error page) as a dismissible notice bar (`PreviewHttpServer.withConfigNotice`, placed in the real `<body>`, past any `<body` text inside head scripts, styles or comments) and one `[zk-preview]` stderr line. What is kept and refused, and why: `zul_preview_spec.md` §2.9. |
| `ProjectLangAddonOverlay` | `main/java/.../mockcore/ProjectLangAddonOverlay.java` | Pure function (#118) that builds the copy of a project directory's classpath `metainfo/zk/lang-addon.xml` ZK reads (`ClasspathZkXml` writes it, `ScopedZkClassLoader` hands it out): an allow-list keeping the add-on's identity, its `<component>` definitions, its client resources (`<javascript>`, `<javascript-module>`, `<stylesheet>`), its `<zscript>` (ZK runs it only on a page whose own zscript runs) and the look-only `<library-property>` entries `ProjectZkXmlOverlay` keeps from a `zk.xml` (`keptLibraryProperty`, the same code). Message loaders, version classes, system properties and the template elements are dropped; a file without an `<addon-name>`, a component without a `<component-name>`, a malformed `<library-property>` and a `<zscript>` with an empty `language` attribute are dropped with a report. What is kept and why: `zul_preview_spec.md` §2.9 (FR-25). |
| `ScopedZkClassLoader` / `IsolatedRuntime` | `main/java/.../ScopedZkClassLoader.java`, `IsolatedRuntime.java` | Builds the classloader a render runs under: the caller-supplied ZK jars plus the isolation-hook classes, child-first for `org.zkoss.*`, parented on the launcher's own classloader (required so reflectively-invoked mock servlet objects share the exact same `Class` identity as the loaded ZK code). Child-first definition holds `getClassLoadingLock(name)` and the loader is `registerAsParallelCapable()`, so the concurrent `/zkau/web/*` burst cannot produce a duplicate-`defineClass` `LinkageError`. |
| `ErrorMapper` / `RenderError` / `RenderResult` / `RenderPhase` / `ResourceResult` | `main/java/.../ErrorMapper.java`, etc. | Turns a render-time exception into the structured JSON failure contract — see "Isolation & structured failures" below. |
| `IsolationMode` / `ForbiddenLoadTracker` | `main/java/.../IsolationMode.java`, `ForbiddenLoadTracker.java` | Test-only levers on the isolation guarantee: `IsolationMode` (`-Dzkpreview.isolation=false`) turns the hooks off to prove the hook-less baseline genuinely fails, and `ForbiddenLoadTracker` records attempted loads under a forbidden package prefix as a second, independent proof. **Both are inert in production** — `Main` passes no tracker; the real guarantee is the classpath boundary plus the `UiFactory` hook. |

### How it works
1. `plugin.xml` registers `ZulPreviewFileEditorProvider` as a `fileEditorProvider`.
2. Opening a `.zul` file creates a `TextEditorWithPreview` (text editor + `ZulPreviewFileEditor`).
3. `ZulPreviewFileEditor` asks the project's `ZulPreviewServerService` to resolve the
   file's module classpath/docroot and ensure a helper JVM is running for that
   (docroot, classpath entries and signature, hash of `WEB-INF/zk.xml` and the classpath `metainfo/zk` config files) key, spawning `zk-preview-launcher.jar` via
   `GeneralCommandLine`/`KillableProcessHandler` if none exists yet.
4. Once the helper JVM reports its port, the preview pane's `JBCefBrowser` loads
   `http://localhost:<port>/<path-to-zul>` directly — the embedded browser renders
   whatever the launcher's `PreviewHttpServer` returns: real HTML on success, or the
   `ErrorPageRenderer` page (phase, message, `file:line`, collapsible stack trace and a
   prefilled GitHub report) on failure.
5. Saving the file triggers a VFS content-change event, debounced then coalesced into
   a browser reload of the same URL.
6. Closing the tab disposes the editor's own resources (browser, listeners) and releases its
   pane; the shared helper JVM is stopped 30 s after the last open pane using it closes, and every one is killed
   when the project itself closes (`ZulPreviewServerService.dispose()`).

### Isolation & structured failures
The core's isolation guarantee — **the previewed project's own ViewModel/Composer/
converter/validator classes are never loaded, not even to fail loudly** — rests on two
things, not on a restricted classpath (an early design considered a ZK-jars-only
classpath allowlist; it was abandoned because ZK's own transitive deps, e.g.
`slf4j-api`, aren't ZK-prefixed and would starve the launcher's own bootstrap — see
`ZkClasspathFilter`'s javadoc):

1. `ScopedZkClassLoader` — child-first for `org.zkoss.*` over exactly what the plugin hands
   over on `--classpath`: the isolation-hook classes, the module's resolved library jars, its
   compiled-output roots and its resource roots (`ZulPreviewServerService.launcherClasspath`;
   the project SDK is excluded). The compiled output is there so a `<zscript>`/`use="…"`/EL
   function naming one of the project's own classes resolves — isolation from ViewModels and
   Composers is the `UiFactory` hook below, not classpath narrowness.
2. `PreviewUiFactory` (`zk-preview-launcher/src/hooks/java/org/zkoss/zkpreview/hooks/PreviewUiFactory.java`),
   registered via `zk.xml`'s `<ui-factory-class>` and compiled in a dedicated `hooks`
   Gradle sourceSet against an old ZK version for maximum binary compatibility:
   - `newComposer(...)` always returns a no-op `PreviewComposer` instead of resolving
     the real composer/ViewModel class name — this single override blocks both
     `apply="user.X"` and the auto-applied MVVM `BindComposer` path, since ZK resolves
     both through the same `UiFactory` call. Bound values consequently render
     empty/placeholder by design, not because of a bug.
   - `getPageDefinition(...)` additionally recognizes an unresolved binding-annotation
     shape (`@name(...)`) leaking through as a literal page path — e.g.
     `<apply templateURI="@load(vm.x)">` when the annotation is malformed enough that
     ZK's own compiler didn't recognize it as annotation syntax — and substitutes a
     synthesized empty page instead of delegating to a real file lookup, matching real
     ZK's "the apply contributes nothing" outcome instead of throwing "Page not found".
3. `PlaceholderInjector` (same `hooks` sourceSet) makes that isolation *legible* rather
   than blank: post-composition it writes each unresolvable binding's expression text into
   the component and appends a dimmed-italic style (merged onto any existing inline style,
   so a styled bound label doesn't render as undimmed literal content), and synthesizes a
   few placeholder rows/nodes for model-bound grids, listboxes and trees so they keep
   their real geometry. A flag attribute prevents double-injection where nested composer
   subtrees overlap. A bound `src` (`<include src="@load(...)">`) is the one exception: ZK
   loads it as a path instead of showing it, so a constant literal is unquoted and included
   for real and any other expression leaves `src` unset (issue #69). Every placeholder is
   also marked with a `data-zkpreview-placeholder` attribute for tools that read the DOM
   (contract in `zk-preview-launcher/README.md`).

When rendering does fail (parse errors, missing zscript classes, invalid component
hierarchies, ...), `ErrorMapper.map(zulPath, throwable)` turns the exception chain into
a `RenderError { phase, message, zulFile, line, column }`, serialized by
`RenderResult.toJson()` as the HTTP 500 body:
```json
{"status":"FAILURE","error":{"phase":"COMPOSE","message":"...","zulFile":"/x.zul","line":7,"column":null}}
```
`phase` is one of `PARSE`, `COMPOSE`, `UNKNOWN` (`CLASSPATH`/`RESOURCE` are reserved
enum values not currently assigned by any code path). `COMPOSE` covers both missing-class
failures (a `ClassNotFoundException` in the cause chain, or BeanShell/zscript's own
"Class: X not found in namespace" message) and, as of this phase, any bare
`org.zkoss.zk.ui.UiException`/subclass reaching the mapper with neither signal — i.e. a
failure raised while ZK builds the component tree from an already-successfully-parsed
document (e.g. "Unsupported parent for row" from placing a `<row>` outside a `<rows>`/
`<grid>` ancestor). `line`/`column` are best-effort: populated only when the failing
layer's own exception message reports a position (guaranteed for BeanShell/zscript
failures; structurally absent for plain `UiException`s like the hierarchy case above —
there is nothing in that exception chain to recover a line from). `ErrorPageRenderer` is
the in-product consumer of this contract; the JSON itself stays the stable integration
surface for any future consumer.

### Limitations (honest, by design)
- **First paint only** (the IDE pane, isolated): no AU (asynchronous update) round-trip is
  driven — the launcher answers `POST /zkau` with an empty response. Client-side interactions
  that require a server round-trip (e.g. a button's `onClick` reaching a real Java handler) are
  not simulated. The standalone launcher's `--isolation off` does process them (FR-34).
- **No user-class fidelity**: ViewModels/Composers/converters/validators are never
  instantiated (the `UiFactory` hook), so MVVM-bound values always render as placeholders
  rather than their real runtime values — this is intentional, not a fidelity bug to fix
  later. Code the page invokes directly — `<zscript>`, `use="…"`, EL functions — *does*
  run, against the module's compiled output, so those pages need a built module.
- **JCEF required for the embedded browser render**: if `JBCefApp.isSupported()` is
  false (e.g. some remote-dev/headless/alternative-JDK IDE runtimes), the pane shows the
  diagnosed reason plus an "open in external browser" fallback; there is no in-IDE
  non-JCEF renderer.
- **No ZK jars on the classpath**: if the previewed file's module has no ZK dependency
  at all — or has one whose jars aren't on disk — the preview pane explains which of the
  two it is rather than attempting a render.
- **Refresh on save**, not on keystroke; one helper JVM per `(docroot, classpath)` pair,
  stopped 30 s after the last open pane using it closes.

The itemized limitation list (L-1 … L-15) and the still-open review findings live in
[zul_preview_spec.md](zul_preview_spec.md) §4 and §5.

---

## ctrlKeys completion and checking (since 2.0.0, issue #95)

### What it does
In a `.zul` file, the value of the `ctrlKeys` attribute (on any ZUL component) gets completion of
navigation key names after `#` (`home`, `end`, …, `f1`–`f12`, `tab`, `space`; the list pops
up as you type, and Ctrl+Space also opens it), and a WARNING over each invalid token that names the token and the
reason, e.g. `Unknown navigation key "#pageup"` or `Invalid ctrlKeys "$a": Shift ($) supports only
navigation keys, e.g. $#f1`.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `CtrlKeysSyntax` | `lang/CtrlKeysSyntax.java` | Pure logic, no IntelliJ types. `check(value)` scans the value character by character the way ZK's client parser (`zul.Widget#setCtrlKeys`) does and returns one `Problem` (offsets within the value, message) per invalid token. `NAVIGATION_KEYS` is the list of names allowed after `#`. |
| `CtrlKeysAnnotator` | `lang/CtrlKeysAnnotator.java` | `Annotator` on `XmlAttributeValue`. Shifts each `Problem` by the value's text offset and reports it as a WARNING. `isCtrlKeysValue()` is the shared guard: an unprefixed `ctrlKeys` attribute, on a component tag that `ZulDomUtil.isZulTag` accepts (empty namespace, the ZUL namespace or its `zul` shorthand), not the `custom-attributes` and `variables` directives, whose attributes are user-defined names, in a file with the `.zul` extension (not `ZulDomUtil.isZKFile`, which also matches `zk.xml` and `lang-addon.xml`). |
| `CtrlKeysCompletionContributor` | `completion/CtrlKeysCompletionContributor.java` | When the text before the caret ends with `#` plus letters or digits, offers `NAVIGATION_KEYS` with a start-only prefix matcher on the part after `#`, so `#f` lists only `f1`–`f12`. |

### Rules
- A token is zero or more modifiers (`^` Ctrl, `@` Alt, `$` Shift, `%` Meta) followed by one key: a
  letter, a digit, or `#` plus the greedy run of letters and digits after it (`#homex` is one
  unknown name, not `#home` + `x`). Letters and key names are case-insensitive.
- Warned: `$` alone before a letter or digit (`$a`); an unknown name after `#` (`#f13`, `#pageup`)
  or none at all (`#`); a repeated modifier in one token (`^^k`); a modifier with no key at the
  end of the value (`^`, `^k@`); a key with no modifier (`k`); any other character (space, `-`).
- Not warned: different modifiers combined (`^@k`, `^$a`), which ZK's parser accepts; an empty
  value; a binding or EL value, i.e. the trimmed value starts with `@name(` (spaces allowed before the parenthesis) or contains `${`; a value written with an XML character or entity reference (`&#94;k`), whose raw text is not what ZK receives.
- Where ZK's parser stops at the first error, the check reports every invalid token. A modifier
  left at the end of the value is reported although the parser ignores it.
- Function keys are exactly `#f1`–`#f12`. ZK's parser reads the number with JavaScript
  `parseInt`, so it also accepts forms such as `#f01` and `#f1x`; the check reports those.
- `#tab` (ZK 9.5.1+) and `#space` (ZK 10.0.0+) are accepted for every ZK version.
- A character outside the Basic Multilingual Plane (an emoji) is one token, warned once.

## Renamed CSS variable warning (since 2.0.0, issue #93)

### What it does
In a ZK 11 module, warns on a CSS variable that ZK 11 renamed, e.g. `--zk-input-disable-color`:
"Renamed in ZK 11 to '--zk-input-disabled-color'". ZK 11 ignores an override of the old name
without any error, so the style silently stops applying. The quick fix "Replace with '<new>'"
changes that name only; the platform's "Fix all 'CSS variable renamed in ZK 11' problems in file"
changes every one in the file. ZK 10 modules, and modules without a `zul` jar, get no warning.
Users can turn it off or change its severity under Settings > Editor > Inspections > ZK.

Places checked: the whole text of a `.css` file (declarations and `var()` references alike), and in a
ZUL file the `style` attribute values and `<style>` content. Other ZUL attributes, comments and
`zscript` are not checked. Not checked: `.css.dsp`, `.less` and other file types.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZkRenamedCssVariableInspection` | `inspection/ZkRenamedCssVariableInspection.java` | `LocalInspectionTool` registered without a `language`, so it runs on any file. `checkFile` skips injected fragments (an IDE that injects CSS into a ZUL `style` attribute would report it twice), finds the CSS text of the file, and returns nothing unless `ZkVersionDetector.isZk11(file)`. |
| `ReplaceRenamedCssVariableFix` | `inspection/ReplaceRenamedCssVariableFix.java` | The quick fix. Its family name is shared by every problem, which is what gives the "Fix all ... in file" action. |
| `RenamedCssVariables` | `inspection/RenamedCssVariables.java` | Old name to new name, read once from the bundled data file. |

### Key resources
- `zkidea/src/main/resources/org/zkoss/zkidea/inspection/zk11-renamed-css-variables.properties` — the 49 rows
  of the "Direct Renames" table of
  [CSS Variables from ZK 10.3 to 11](https://docs.zkoss.org/zk_style_customization_guide/migration_guides/css_variables_10_3_to_11).
  The "New Component-Specific Variables" table is left out because its old variables still exist
  (e.g. `--zk-button-border-radius`); so is "Variables Without Compatibility Fallbacks".
- `zkidea/src/main/resources/inspectionDescriptions/ZkRenamedCssVariable.html` — the description shown in Settings.

### How it works
1. **No CSS PSI.** IntelliJ Community has no CSS support: there a `.css` file is plain text (or
   TextMate), while Ultimate gives it CSS PSI. The inspection therefore works on text: a `.css` file
   is told by its extension, never by its language or PSI class, and the whole file is the one
   element its problems are reported on. In a `.zul` file (not `zk.xml` or `lang-addon.xml`) the elements are each
   `style` attribute value and the text elements of each `<style>` tag.
2. **Whole-token match.** Each element's text is scanned for `(?<![\w-])--zk-[\w-]+` and each whole
   name is looked up in the table. An old name is often a prefix of its new name
   (`--zk-menu-background` → `--zk-menu-background-color`), so a substring match would flag new
   names and a second fix would corrupt them.
3. **Fix-all and offsets.** The platform applies "fix all" in reverse order of line, then element,
   then message, so the problems of one line in one element (a `style` attribute, a one-line CSS
   rule) run in no fixed order, and a fix of a different length moves the others' ranges. Each fix
   therefore replaces the whole-token occurrence of its own old name nearest the reported offset:
   with no earlier edit that is the reported one, and in "fix all" every fix replaces one remaining
   occurrence of its name, so all of them are replaced.

Tested by `ZkRenamedCssVariableInspectionTest` (fixture tests, in the `dom` test package to attach
the ZK 10 / 11 test libraries) and `RenamedCssVariablesTest`. Manual fixtures:
`manual-test-zk11/src/main/webapp/theme.css` and `renamed-css-variables.zul`.

---

## Marble utility classes (since 2.0.0, issue #89)

### What it does
In a `.zul` file of a ZK 11+ project that uses the Marble theme, the CSS-class attributes get the
Marble utility classes (`z-*`) that the project's own `zul` jar declares in
`web/zul/css/utility-classes.json`:
- **Completion** (Ctrl+Space) of every class, filtered by the word at the caret. Picking an item
  replaces only that word, and a class already in the value is not offered again. Each item shows its
  `category` and its `css`.
- **Quick Documentation** (Ctrl+Q), on a completion item or on a class written in the value: the
  `css` and `category`, plus the `media` condition, the full `selector` and the CSS variables to set
  (`inputs`) where the manifest gives them. The manifest has no prose description.
- **A weak warning** with a quick fix on a class that is very likely misspelled, e.g.
  `Unknown utility class 'z-d-flx'. Did you mean 'z-d-flex'?`

Covered attributes: `sclass` and every `*Sclass` attribute (`iconSclass`, `contentSclass`, ...) on a
ZUL component, and `class` on elements in the `native` / `xhtml` namespaces (short or full URI).
`class`, `zclass` and `style` on a ZUL component are not CSS class lists and are left alone, as are
binding and EL values (`@load(...)`, `${...}`).

### Key classes (`marble` package)

| Class | Role |
|-------|------|
| `UtilityClassCatalogs` | The single rule that decides whether a file gets utility classes and from which list (see "Which list a file uses"). Completion, documentation and the inspection all ask here. Takes the element's original file, so it also works on the completion copy. |
| `UtilityClassCatalog` / `UtilityClass` | The list (by name, in manifest order) with its source (`PROJECT_JAR` or `BUNDLED`), and one manifest entry. `closestMatch` gives the typo suggestion. |
| `UtilityClassManifests` | Parses a manifest with the platform's Gson. A project manifest is parsed once per file content and shared by every module using the jar (kept as user data on the `VirtualFile` with its modification stamp; the platform forbids a `CachedValue` there). A manifest that cannot be read, has an unknown `schemaVersion` or an entry without `name`, `category` or `css` gives no list and is logged once as a warning. Also loads the bundled copy. |
| `MarbleTheme` | Reads `org.zkoss.theme.preferred` from the page's `zk.xml` through PSI, so an unsaved edit counts. Cached on the page until any PSI change, VFS structure change or root change, so editing or adding `zk.xml` takes effect at the next completion. |
| `DeclaredZulJars` | Tells when no `zul` library is on disk but a declared one is named as version 11 or later (`zul-11.0.0.jar`, `zul-11.0.0-Beta.jar`), i.e. Maven has not downloaded it yet. Cached per module until the roots change. |
| `UtilityClassAttributes` | Which attribute values hold CSS classes (rules above). The ZUL tag test is `ZulDomUtil.isZulTag` (empty namespace, the ZUL namespace or its `zul` shorthand), minus `custom-attributes` / `variables`. |
| `ClassListValue` | Splits a value into whitespace-separated classes with their ranges and marks binding/EL values as dynamic. |
| `UtilityClassCompletionContributor` | The completion. `DumbAware`: nothing it reads needs an index. |
| `UtilityClassDocumentationProvider` | The Quick Documentation (`lang.documentationProvider` for XML); `Target` is the fake PSI element carrying one class. |
| `UnknownUtilityClassInspection` | The misspelling check (`localInspection`, short name `UnknownUtilityClass`, WEAK WARNING, on by default) and its quick fix. |
| `EditDistance` | One-edit test where swapping two adjacent characters counts as one edit. |

### Which list a file uses
| Case | Result |
|------|--------|
| Not a `.zul` file (`zk.xml`, `lang-addon.xml`, ...), or no module | Nothing |
| `org.zkoss.theme.preferred` set to anything but `marble` | Nothing |
| ZK 11+ by `ZkVersionDetector.isZk11` and the jar has a readable manifest with `schemaVersion` 1 | The project's list: completion, documentation, warnings |
| ZK 11+ but the manifest is unreadable or has an unknown `schemaVersion` | Nothing, one log entry; the bundled list does not stand in |
| ZK 11+ but the jar has no manifest (11.0 FL builds before 2026-10-28) | Nothing |
| Not ZK 11 by version, no `zul` library on disk, a declared `zul-<major>.*.jar` with major 11+ | The bundled list (`marble/utility-classes.json`, from `zul-11.0.0-Beta`): completion and documentation only, items marked "(bundled)", no warnings |
| Anything else (ZK 10 or older, no ZK) | Nothing |

`zk.xml` is the first `WEB-INF/zk.xml` in the page's directory or above it, within the project
content; otherwise `metainfo/zk/zk.xml` in a source or resource root of the module (Spring Boot).
A theme chosen at run time by cookie or by theme-jar priority cannot be seen and counts as Marble.

### Misspelling rule
A class is reported only when it starts with `z-` but not `z-icon-`, is not in the manifest, and a
manifest name is exactly one edit away (insert, delete, replace, or swap two adjacent characters);
the suggestion is the first such name in manifest order. The issue asked for distance 2, but with 2
ZK component classes such as `z-grid`, `z-panel`, `z-menu` or `z-a` were taken for typos of
`z-d-grid`, `z-paper`, `z-me-0` or `z-h1`; with 1, none of the 197 element names of the bundled
`zul.xsd` written as `z-<element>` is reported against the 11.0.0-Beta manifest.

### Tests
`UtilityClassCatalogsTest` (one test per row of the table above, malformed manifests, caching and
refresh), `UtilityClassCompletionTest`, `UtilityClassDocumentationTest` and
`UnknownUtilityClassInspectionTest` (enabled through its `plugin.xml` registration) are fixture tests
on fake `zul` library roots built per test (`ZulLibraries`). `CompletionCopyZk11Test` confirms that
`ZkVersionDetector.isZk11` also holds on the completion copy's element. Manual fixture:
`manual-test-zk11/src/main/webapp/utility-classes.zul`.

## Implicit object and component id completion (since 2.0.0, issue #4)

### What it does
In a `.zul` file, completion at the start of a name in zscript code offers the names ZK resolves
without a declaration: the implicit objects (`self`, `event`, `session`, `page`, ...) and the ids of
the components the code can reach, each with a short type text (`Component`, `Event`, `Map`, or the
tag name for an id, e.g. `window`). In the popup the ids come first, nearest ID space first, then
the implicit objects, all below other contributors' items such as `@command()` on an MVVM page.
Only names are completed: after a `.` (`mywin.`, also across whitespace such as `mywin. se` or a
line break) nothing is offered, and neither inside a string literal or a comment.

### Key classes

| Class | Path | Role |
|-------|------|------|
| `ZkImplicitVariableCompletionContributor` | `completion/ZkImplicitVariableCompletionContributor.java` | Decides whether the caret is in zscript code and at the start of a name (scanning the code before the caret for an open string or comment), takes the identifier before the caret as the prefix, and adds the implicit objects and visible ids. |
| `ImplicitObject` | `completion/ImplicitObject.java` | The table of implicit object names and their type texts: `EVERYWHERE` and `IN_FOR_EACH`. |
| `IdSpaceScope` | `dom/IdSpaceScope.java` | `visibleIds(XmlTag)`: the ids visible from the tag that holds the code, nearest ID space first, each with its tag name. |

### Rules
- **Where.** The value of an unprefixed `on[A-Z]*` attribute; the text of `<attribute name="onXxx">`;
  the text of `<zscript>`, CDATA included. Not when the code starts, after whitespace, with `@`
  (an MVVM annotation such as `@command('save')`, see section 3), in an attribute value and in
  an `<attribute>` or `<zscript>` text alike; not for a prefixed attribute such as `w:onClick`
  (client-side JavaScript), not in other attributes, and not in files `ZulDomUtil.isZKFile`
  rejects. No `viewModel` is needed.
- **Strings and comments.** The code from its start to the caret is scanned, and nothing is
  offered when the caret is inside an open string literal (`'...'` or `"..."`, with backslash
  escapes), a `//` line comment or an unclosed `/* */` block comment. The code is the decoded
  text: in an attribute value the XML quotes are not part of it and `&quot;` is a `"`, so
  `onClick="alert('Hi se|')"` and `onClick="alert(&quot;Hi se|&quot;)"` are both inside a string;
  in a body the `<![CDATA[` and `]]>` markers are not part of it. The scan starts at the start of
  the attribute value or of the XML text node that holds the caret.
- **Namespace.** The tag that holds the code (the tag of the `onXxx` attribute, the `<attribute>` or
  the `<zscript>`) must be a ZUL tag (`ZulDomUtil.isZulTag`: no namespace, the ZUL schema URL, or
  the `zul` shorthand), so a native `<n:div onClick="...">` gets no completion. In the ID space
  walk, only ZUL tags own an ID space or hold a visible id: a native element (`n:window`,
  `n:div id="x"`) becomes an `HtmlNativeComponent`, which is no `IdSpace` and implements
  `NonFellow` (`Native extends NonFellow`), so its id is never a fellow; the ZUL tags inside it
  still belong to the enclosing ID space. Tags of other component namespaces, such as `xhtml`, are
  treated the same way, although ZK makes their ids fellows.
- **Implicit objects.** The 18 names of ZK's `Components.getImplicit` (`log`, `self`, `spaceOwner`,
  `page`, `desktop`, `session`, `application`, `componentScope`, `spaceScope`, `pageScope`,
  `desktopScope`, `sessionScope`, `applicationScope`, `executionScope`, `requestScope`,
  `execution`, `arg`, `param`) plus `event`, which ZK sets while an event listener runs, in all
  three places. `each` and `forEachStatus` only in a `<zscript>` whose parent or another ancestor
  has a `forEach` attribute or is a `<template>` named `model` or `model:*` (e.g. `model:group`),
  the template a component such as `listbox`, `grid` or `tree` renders its model with: ZK resets
  them once the element or item is created, so an event handler cannot use them (ZK Developer's
  Reference, "Iterative Evaluation"; for a model template, `ListboxDataLoader` passes their
  resolver to `Template.create`, which `UiEngineImpl` keeps only while the items are created).
- **Visible ids.** ZK finds a name by walking up the parents and searching every ID space it passes
  (`AbstractComponent.getAttributeOrFellow`), ending at the page. So the ids of the current ID space
  and of every outer one are visible, but not the ids inside a nested ID space; the nested owner's
  own id is visible, since it belongs to the outer space. An id in two visible spaces is listed once,
  from the nearer one. ID space owners are the ZUL built-in tags whose class implements
  `org.zkoss.zk.ui.IdSpace`: `window`, `idspace`, `include` and `macro`. A macro component declared
  with `<?component macroURI?>`, or a `use` class that implements `IdSpace`, is not recognised.
- An id that is not a Java identifier (`my-btn`, `${...}`) is not offered, since zscript cannot name it.
- **An id hides an implicit object of the same name.** For `<button id="page"/>` or `id="event"`
  only the id is listed (with its tag name as type text), since ZK's
  `GenericInterpreter.getFromNamespace` looks up fellows before implicit objects. For simplicity
  the rule also hides `each` and `forEachStatus`, although ZK does not always resolve those after
  fellows: a `forEach` sets them as attributes of its scope, which `getAttributeOrFellow` checks
  before the fellows of each ID space it passes.
- Not offered: variables declared in `<zscript>`, names from a `<?variable-resolver?>`, and EL
  (`${...}`) or MVVM binding positions.

### Tests
`ZkImplicitVariableCompletionTest` (fixture tests). Manual fixture:
`manual-test/src/main/webapp/implicit-variable.zul`.

---

## `<custom-attributes>` completion (since 2.0.0, issue #65)

### What it does
In a `.zul` file, inside a `<custom-attributes>` tag in the ZUL namespace (none, the ZUL URI or the
`zul` shorthand; not `native` or other namespaces):
- **Name completion**: the element's own `scope`, `composite`, `if` and `unless` first, then the ZK
  library properties that can be set at page or component scope. Inside a component, the properties
  of that component come right after the element's attributes (`org.zkoss.zul.listbox.*` inside
  `<listbox>`). A name also matches by its last segment, so typing `rod` finds
  `org.zkoss.zul.listbox.rod`. Names already on the tag are not offered. Each item shows the default
  value and, in grey, the version it appeared in, `EE` and restrictions such as "page scope only".
  Picking a name adds `=""` with the caret inside, unless a value follows already.
- **Value completion**: `scope` (`component`, `space`, `page`, `desktop`, `session`, `application`),
  `composite` (`none`, `list`, `map`), `true`/`false` for boolean properties, and the listed values of
  the enumerated ones (`autoSort`: `true`, `false`, `ignore.change`; `responsive`: `stacking`, `none`).
  Integer and free-text properties, and names outside the list, get nothing.
- **Nothing is checked**: the schema's `xs:anyAttribute` stays, so any other name is still valid.

### Version filter
A property is offered only when the module's ZK version (`ZkVersionDetector.zkVersion`, from the
`zul` jar's `<version-uid>`) is at least its `since`. Only the leading numbers count, so an FL, Beta
or SNAPSHOT build counts as the release it is numbered after (`11.0.0.FL.20260812` and `11.0.0-Beta`
are 11.0.0). A property without `since` (`grid.rod`, `listbox.rod`) is always offered. When the
version is unknown (no module, no `zul` jar on disk yet), every property is offered. The list has no
"removed in" version: none of the 33 properties has been removed from ZK.

### Data source
`zkidea/src/main/resources/org/zkoss/zkidea/completion/custom-attributes.json` is generated by
`tool/custom-attributes/generate_catalog.py` from a local zkdoc checkout (commit recorded in the
file's `source`). A property is taken when its `zk_config_ref` page includes
`all-scopes-available.html`; name, default (the first `Default:` on the page), `since` (the lowest
`supported-since` on the page) and `EE` come from the page. The generator's override table supplies
what the pages do not say, and the generator fails when a page needs an override it lacks or an
override names no page. The pages' names and scopes were checked against the ZK source code
(`Utils.testAttribute` versus `Library.getProperty`) and the errors found were corrected in zkdoc.
The overrides only add what the pages leave out (#65-D2):

| Property | Override | Reason |
|----------|----------|--------|
| `org.zkoss.zk.ui.input.grouping.allowed` | Note "page scope only" | ZK reads it from the page only (`HtmlPageRenders`) |
| `org.zkoss.zul.tree.initRodSize`, `tree.maxRodPageSize`, `tree.throttleMillis` | `EE` | `Tree` reads them only when the EE feature is present |
| `grid`/`listbox`/`tree` `.autoSort`, `grid`/`listbox` `.responsive`, `.responsive.columns` | Value kind and values | The pages list the values in prose only |

The 33 properties are the 33 all-scopes pages. Regenerate after the Configuration Reference
changes and commit the script and the JSON together; the build never needs zkdoc.

### Key classes (`completion` package)

| Class | Role |
|-------|------|
| `CustomAttributesCompletionContributor` | Name and value completion, the ranking (`NameRankWeigher`, placed before the platform's `liftShorter`, which would otherwise lift `image.preload` above `listbox.preloadSize` because of its `preload` lookup string), the version filter and the `=""` insert handler. Its ZUL-tag test is `ZulDomUtil.isZulTag`. `DumbAware`. Registered with `order="first"`, or the platform's `xml:base`, `xml:id`, ... would lead the popup. |
| `CustomAttributesCatalog` / `CustomAttribute` | The bundled list, read once with Gson: the element's attributes and the library properties, each with value kind, values, default, `since`, `EE` and note. |
| `ZkVersion` (`dom`) | The leading numbers of a `<version-uid>` and their comparison. |

The documentation link is not shown yet (#65-D3); the JSON keeps each entry's `docPath` for it.

### Tests
`CustomAttributesCompletionTest` (fixture tests; the version cases attach `zul` roots of a given
version with `ZulLibraries`), `CustomAttributesCatalogTest`, `ZkVersionTest` and the `zkVersion`
cases of `ZkVersionDetectorTest`. Manual fixtures: `manual-test/src/main/webapp/custom-attributes.zul`
(ZK 10.1.0) and `manual-test-zk11/src/main/webapp/custom-attributes.zul` (ZK 11.0.0-Beta).

---

## Event listeners of ZUL components (since 2.0.0, issue #97)

### What it does
Answers "what runs on the server when I click this component?" inside the ZUL editor, by static
analysis of the page and the Java classes it names (nothing runs):
- **Gutter icon.** A component tag with event listeners gets a lightning icon on the line of its
  start tag. The icon is hollow when none of the tag's listeners can be determined statically.
  Hovering shows a one-line summary, e.g. `onClick ×2, onOK (forwarded), 1 not determinable statically`.
  The icon can be turned off under Settings > Editor > General > Gutter Icons ("ZK event listeners").
- **Popup.** Clicking the icon lists one row per listener: event, how it is declared, and the
  handler, e.g. `onClick  @Listen #save  → OrderComposer.doSave()`. A forward is followed to the
  listeners of its target (`onOK  forward → win.onSubmit → @Listen #win  → OrderComposer.submit()`),
  ending in `(no handler)` or `(cycle)` when that is where it goes. Rows that cannot be determined
  statically end with `(cannot be determined)`. Choosing a row navigates to the Java method, the
  event attribute, the `<attribute>` element or the forward's target tag; client rows have no target.
  Go to Related Symbol (Navigate | Related Symbol...) offers each listener's direct target: for a
  forward that is the target tag, not the handler the popup row ends at.
- **Two warnings** (inspections in the ZK group, on by default):
  - `Selector '#sav' of OrderComposer.submit() matches no component`, on the composer's class name
    in `apply`, when a `@Listen` selector selects no component of the page.
  - `'lst' not found in this ID space`, on the name in a `forward` target that the page cannot have.

Listener sources:

| # | Source | Example | Where it is listed |
|---|--------|---------|--------------------|
| S1 | Event attribute (zscript or EL) | `onClick="doSave()"` | The tag |
| S2 | MVVM command | `onClick="@command('save')"`, `@global-command` | The tag; resolved through the existing command references, so aliases, multi-name `@Command` and the ViewModel hint comment work, and each binding reaches only its own kind (`@Command` or `@GlobalCommand`) |
| S3 | `<attribute name="onClick">` | zscript body | The parent tag |
| S4 | `forward` | `forward="onOK=win.onSubmit"` | The tag, followed to the target's listeners in the popup |
| S5 | `@Listen` of a `SelectorComposer` | `@Listen("onClick = #save")` | Each selected component |
| S6 | `onX$id` of a `GenericForwardComposer` | `public void onClick$save(Event e)` | The component `id` names |
| — | Plain `onX` of a `GenericComposer` subclass | `public void onSubmit(Event e)` | The `apply` tag |
| S7 | Listeners added in code | `comp.addEventListener(...)` | The `apply` tag, undetermined |
| S8 | Client listener | `w:onClick`, `<attribute w:name="onClick">` | The tag, marked client, no navigation |

Undetermined entries are put on the tag they belong to when that is known (`@command(vm.x)`, an EL
or unresolved forward target) and otherwise only on the `apply` tag (an EL `apply`, a composer class
or superclass that cannot be found, a complex or non-constant `@Listen` value, S7); tags below the
`apply` tag get no marker for them. `apply="org.zkoss.bind.BindComposer"` adds nothing: MVVM commands
come from the bindings.

### Key classes (`listener` package)

| Class | Role |
|-------|------|
| `ZulListenerModel` | The output: listeners by component tag in document order, unresolved forwards and unmatched selectors. One per file, cached until any PSI change (a Java method body can change the result). |
| `ZulListenerModelBuilder` | Builds the model in one tag walk (S1–S4, S8), then the composers. A listener found twice on one tag (`onClick=#a; onClick=button`) is kept once. |
| `ListenerEntry` / `ListenerSource` | One listener: event, source, navigation target, whether it is determined, the popup's detail text, the forward target. |
| `ZulPages`, `ComponentTags` | Which files are ZUL pages (`.zul`, `.zhtml`), which tags are components, event names, client and native namespaces. |
| `CommandListeners` | S2 from `ZkCommandReference` results. |
| `IdSpaceIndex` | ID spaces, fellows and dynamic content of a page (R1–R4). |
| `ForwardParser` / `ForwardResolver` | S4 syntax (R8) and target lookup (R9). |
| `ComposerAnalyzer` / `ComposerFacts` / `ComposerKind` | What a composer class declares (S5–S7, R7), cached per class. |
| `ListenParser` / `SelectorMatcher` / `ComposerListeners` | `@Listen` syntax and matching (R5), and placing every composer listener. |
| `ZulEventListenerLineMarkerProvider` | The gutter icon (`RelatedItemLineMarkerProvider`): only on the start-tag name token, only reads the cached model; rows are built on click. |
| `ListenerSummary`, `EventListenerIcons` | The tooltip text; the plugin's own SVG icons (`icons/eventListener*.svg`, with `_dark` variants). |
| `EventListenerPopup` | The rows (`rows`, the test seam) and the `JBPopupFactory` list (`show`). |
| `ListenSelectorMatchesNothingInspection` | `ZkListenSelectorMatchesNothing`: reads `unmatchedSelectors`. |
| `ForwardTargetNotFoundInspection` | `ZkForwardTargetNotFound`: reads `unresolvedForwards`. |

### ID-space and listener rules
The rules copy ZK's behaviour; the sources are in the ZK repository, cited by class and method.

- **R1 Space owners.** `window`, `idspace`, `include`, a macro component that is not
  `inline="true"`, and a component declared with `<?component ... extends="window|idspace|include"?>`
  own an ID space; `panel`, `div`, shadow elements and `<zk>` do not. Without an owner the page is the
  space. (`Window`, `Idspace`, `Include` implement `IdSpace`; `Macro` extends it; `Parser` handles
  `inline` macros.)
- **R2 An owner is a fellow of two spaces**, its own and the enclosing one
  (`AbstractComponent.addToIdSpaces`).
- **R3** A tag looks fellows up in its own space when it is an owner, else in its nearest owner's.
- **R4 Run-time content.** An id written as EL or a binding is not a fellow, nor is a tag inside
  `<template>`. Templates, includes, macros, `<apply template|templateURI>`, `fulfill`, and a tag with
  an EL or binding id make their subtree "dynamic": a miss there is never reported.
- **R5 `@Listen`** (`SelectorComposer` → `Selectors.wireEventListeners`, `ComponentIterator`).
  (a) One distinct selector that starts with an id (`#id`, `type#id`) is looked up with
  `getFellowIfAny` in the `apply` tag's space, which may lie outside its subtree, then the type is
  checked (`ComponentIterator.getCommonSeqLength`). (b) Anything else (a type, a comma list) is
  matched against the `apply` tag and every descendant, across nested windows
  (`buildFirstChildCtx`); types compare ignoring case. (c) Clauses split on `;`, except inside quotes;
  `=` inside `[...]` does not split a clause; a clause without event means `onClick`; `onClick(10)` sets
  a priority (`Selectors.splitListenAnnotationValues`). (d) Only public non-static methods count, an
  overriding method once. (e) Wiring runs again at `onCreate`, so a miss is undetermined, not
  reported, when run-time content may supply the component (R4), when the composer registers
  listeners in code (S7), or when the selector is complex (combinators, classes, attributes,
  pseudo-classes) or not a constant.
- **R6 `onX$id`** (`ConventionWires.addForwards`). Ids are read right to left; each is looked up from
  the previous component with `getAttributeOrFellow(id, true)` (its space, then enclosing ones). ZK
  skips an id it cannot find, so nothing is listed unless run-time content may supply it.
- **R7 Plain `onX`** of a `GenericComposer` subclass is registered on the `apply` tag
  (`GenericEventListener.bindComponent`); the methods of ZK's own base classes (`onEvent`) are left out.
- **R8 `forward` syntax** (`ComponentsCtrl.applyForward`, `parseEventExpression`). Items split on
  `,` outside quotes and parentheses; an item without `=` forwards `onClick`; an empty right side keeps
  the source event; `(data)` is dropped; the last `.` separates path and event; no path means the
  default target.
- **R9 `forward` target** (`AbstractComponent.resolveForwardTarget`, `Components.pathToComponent`).
  No path: the space owner, or the topmost component when the page is the space. `.`/`self` is the
  component, `spaceOwner` its owner, `a/b` fellow `b` of the space `a` owns (a name after a component
  that owns no space is not found). A name is found in the component's space or any enclosing one,
  because ZK first evaluates the path as EL. EL paths, `/...`, `..` and implicit objects
  (`Components.getImplicitNames`) are undetermined. A missing name is reported only when the page has
  no `<zscript>` and no `<?variable-resolver?>`, no enclosing `<custom-attributes>`/`<variables>`
  declares it, and no searched space is dynamic (R4); otherwise it is undetermined.
- **R10 Client listeners.** Attributes in the `client` namespace (short or full URI) named `on[A-Z]…`,
  and `<attribute w:name="onX">` (`Parser.isClientNamespace`). `client/attribute` (`ca:`) attributes are
  DOM attributes, not listeners. A lower-case `onclick` is no event (`Events.isValid`).

### Limitations
- Listeners added in code (S7) are never resolved, only listed as undetermined on the `apply` tag.
- Warnings are ZUL-side only: a `@Listen` typo is shown on the `apply` of the page that is open, not
  on the Java annotation, and a composer shared by several pages is checked per page.
- A custom `$` separator (`GenericForwardComposer(char)`) is not detected; an `onX$typo` method that
  matches nothing is neither listed nor reported (ZK skips it silently).
- `@global-command` resolves only against the nearest ViewModel (existing behaviour).
- Composer kinds need the ZK jars on the module's classpath; without them a composer is undetermined.
- Neither the gutter nor the inspections run while indexing (not `DumbAware`).

### Tests
Fixture tests in the `listener` test package: `EventListenerCollectorTest`, `EventListenerCommandTest`,
`IdSpaceIndexTest`, `ForwardListenerTest`, `ComposerListenerTest`, `ListenSelectorMatchTest`,
`ZulEventListenerLineMarkerTest` (the `plugin.xml`-registered provider),
`ListenSelectorMatchesNothingInspectionTest` and `ForwardTargetNotFoundInspectionTest` (enabled through
their registrations); plain JUnit: `ForwardParserTest`, `ListenParserTest`. `EventListenerSampleTest`
runs the gutter and inspections over the manual fixture `manual-test/src/main/webapp/event-listeners.zul`
(composers and ViewModel in `manual-test/src/main/java/com/example/plugin/test/listener/`).

---

## Shared Utilities

| Class | Path | Role |
|-------|------|------|
| `ZulDomUtil` | `dom/ZulDomUtil.java` | Central utility for ZK file detection (`isZKFile`, `isZkConfigFile`, `isLangAddonFile`) and ViewModel detection (`hasViewModel`). Used by completion, descriptors, validation, and browser URL features. |
| `ZkVersionDetector` | `dom/ZkVersionDetector.java` | A module's ZK version (`zkVersion`, issue #65) and whether it uses ZK 11+, read from its `zul` jar's version, and its utility-class manifest (see section 1). |
| `ZKPathManager` | `project/ZKPathManager.java` | Provides plugin temp/resource paths. Used by `ZKProjectsManager`, `ZKMavenArchetypesProvider`, and `ZKNews`. |

---

## Plugin Configuration

All extensions and actions are registered in `zkidea/src/main/resources/META-INF/plugin.xml`:

| Extension Point | Implementation | Purpose |
|----------------|----------------|---------|
| `standardResourceProvider` | `ZulSchemaProvider` | ZUL XSD schema |
| `standardResourceProvider` | `ZkConfigSchemaProvider` | zk.xml XSD schema |
| `standardResourceProvider` | `LangAddonSchemaProvider` | lang-addon.xml XSD schema |
| `typedHandler` | `ZulTypedHandler` | Auto-popup on `@` |
| `completion.contributor` | `MVVMAnnotationCompletionProvider` | MVVM annotation completion |
| `completion.contributor` | `StubonlyDescendantsCompletionContributor` | Component names in `stubonlyDescendants` (#94) |
| `gotoDeclarationHandler` | `GotoJavaClassHandler` | Class navigation |
| `webBrowserUrlProvider` | `WebBrowserUrlProvider` | Open in Browser URL |
| `java.programPatcher` | `MavenRunnerPatcher` | Capture Jetty port |
| `fileIconProvider` | `ZulIconProvider` | ZUL file icon |
| `xml.elementDescriptorProvider` | `ZkDomElementDescriptorProvider` | XML element descriptors |
| `projectService` | `ZkDomElementDescriptorHolder` | Schema choice and descriptor caching |
| `xml.schemaProvider` | `ZkLibrarySchemaProvider` | ZUL / zk.xml namespace → module's schema |
| `annotator` | `ZkXmlValidationAnnotator` | lang-addon.xml validation |
| `annotator` | `CtrlKeysAnnotator` | `ctrlKeys` syntax warnings |
| `completion.contributor` | `CtrlKeysCompletionContributor` | `ctrlKeys` navigation key completion |
| `annotator` | `StubonlyDescendantsAnnotator` | Unknown and managed-child names in `stubonlyDescendants` (#94) |
| `completion.contributor` | `UtilityClassCompletionContributor` | Marble utility class completion in `sclass`, `*Sclass` and native `class` (#89) |
| `lang.documentationProvider` | `UtilityClassDocumentationProvider` | Quick Documentation for Marble utility classes (#89) |
| `localInspection` | `UnknownUtilityClassInspection` | Misspelled Marble utility class warning and quick fix (#89) |
| `completion.contributor` | `CustomAttributesCompletionContributor` | Name and value completion in `<custom-attributes>` (#65) |
| `codeInsight.lineMarkerProvider` | `ZulEventListenerLineMarkerProvider` | Event listener gutter icon and popup (#97) |
| `localInspection` | `ListenSelectorMatchesNothingInspection` | `@Listen` selector that matches no component (#97) |
| `localInspection` | `ForwardTargetNotFoundInspection` | `forward` target not found in the ID space (#97) |
| `postStartupActivity` | `ZKProjectsManager` | Schema/archetype updates |
| `postStartupActivity` | `ZKNews` | News notifications |
| `postStartupActivity` | `ZulFileTypeRegistrar` | File type association fix |
| `archetypesProvider` | `ZKMavenArchetypesProvider` | Maven archetypes |
| action group | `ZK_Feedback_Group` | Help menu links |