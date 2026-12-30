# ZUL Layout Preview — Engineering Contract, Limitations & Open Findings

> The engineering layer of the Layout Preview documentation. The user-facing guide is
> [zul-preview-feature.md](zul-preview-feature.md); the class-by-class map is
> [feature_overview.md §10](feature_overview.md).
>
> Derived from the source under `zkidea/src/main/java/org/zkoss/zkidea/preview/` and
> `zk-preview-launcher/`. **Status: shipped since plugin 1.0.0; describes plugin 2.0.0 plus master.**
> Features that are specified but not built are in [zul_preview_proposals.md](zul_preview_proposals.md).

---

## 1. Purpose

Add a side-by-side preview to the `.zul` editor (Markdown-editor style): the left pane is the
normal ZUL text editor, the right pane shows the **actual HTML that ZK's own engine produces for
the page's first paint**, refreshed on save. The render runs in a separate helper JVM that drives
the *project's own ZK jars* and, in the mode the plugin uses (isolation on, the default), never
instantiates the project's ViewModels or Composers.

**Guiding principle.** The preview exists to show how a page renders at the lowest cost to the
user. Anything the helper JVM would load or run that does not serve that goal, or works against it,
is excluded as far as possible: this is why controllers do not run by default. Some UI logic lives
in controllers, so the launcher can run them on request (`--isolation off`, with a per-render
budget; see `ControllerPolicy`). Technical decisions about what the preview loads, keeps or keeps
running follow this principle.

---

## 2. Functional specification

### 2.1 Editor registration
- **FR-1** For any file whose extension is `.zul` (case-insensitive), the plugin offers a
  `TextEditorWithPreview` split editor and hides the default plain XML editor
  (`getPolicy() == HIDE_DEFAULT_EDITOR`). — `ZulPreviewFileEditorProvider`
- **FR-2** `accept()` is a pure extension check (no PSI), so it never fires for
  `zk.xml` / `lang-addon.xml` / other `.xml` that share the built-in XML `FileType`.

### 2.2 Environment gating (what the preview pane shows)
The preview pane is a card panel that shows exactly one of: *loading*, *browser*, or *message*. It
resolves to a live render only when **all** of the following hold; otherwise it shows an
explanatory message with a "Report on GitHub" link (see FR-19).

- **FR-3 (JCEF)** The embedded browser render requires JCEF. When JCEF is unavailable — for **any**
  reason — the pane does not merely fail: `JcefAvailability` names the cause and the remedy
  (`BOOT_JDK_NO_JCEF` — the boot runtime is not a JetBrains Runtime · `JCEF_PLUGIN_UNAVAILABLE` —
  2026.2+ ships JCEF as the bundled *Web Browser (JCEF)* plugin and it is disabled or missing ·
  `REGISTRY_DISABLED` — `ide.browser.jcef.enabled` is off · `INITIALIZATION_FAILED` — JCEF is
  present but the browser would not start · `INCOMPATIBLE`) and the card offers an **"Open preview
  in external browser"** link, so the preview server still works and only the *display* moves out of
  the IDE. There is no in-IDE non-JCEF renderer.
  Missing JCEF must never cost more than the preview: no class the `.zul` editor links without JCEF
  may name a JCEF type, or the editor itself fails to link (issue #66). Only `JcefPreviewBrowser`,
  what it alone reaches (`PreviewContextMenu`), and the guarded probe `JcefAvailability` name one.
  A guard must sit in a class that links without the thing it checks for. A JCEF check in
  `ZulPreviewFileEditor`'s constructor never ran where JCEF was unreachable: the class's own bytecode
  names `org.cef` types, so the JVM failed verification at `new ZulPreviewFileEditor(...)`, and the
  provider's `HIDE_DEFAULT_EDITOR` then hid the whole `.zul` editor. Reach the optional type only
  through a seam whose declared type does not name it (a static factory returning the interface loads
  nothing at verification time, JVMS 4.10.1.2).
  Only `NoClassDefFoundError` means "JCEF is not on this classloader." Other `LinkageError`s, such as
  `ExceptionInInitializerError` from `JBCefApp`'s own initializer (observed against the 2026.2 jars as an
  NPE from `ApplicationManager.getApplication()`), mean "present but broken" and get a different message.
  The plugin verifier does not model plugin classloader visibility. `runPluginVerifier` (verifier-cli
  1.409, IU-262.8665.258) reported "Compatible" both for the build with the new `<depends>` line and for a
  control build with that line stripped. Only a real IDE run, or a test that links the class with the
  packages hidden, is evidence for a visibility question (see `testing-guide.md` §1).
  — `ZulPreviewFileEditor` ctor, `JcefAvailability`, `PreviewBrowser`, `PreviewEditorLinkageTest`
- **FR-4 (ZK present)** The previewed file's **IntelliJ module must have at least one ZK jar on
  its resolved runtime classpath**. `ZkClasspathFilter.detectZkPresence` classifies three states,
  and the message differs per state: `PRESENT` → render · `NONE` → `NO_ZK_JARS` ("declare ZK as a
  dependency") · `DECLARED_BUT_MISSING` → `STALE_CLASSPATH` ("ZK is declared but the jars are not
  on disk — re-import/re-sync"), because a wiped local repo used to be reported as a missing
  dependency the user demonstrably had.
  — `ZulPreviewServerService.onTargetResolved`, `PreviewResult`
- **FR-5 (server up)** If the helper JVM fails to start or report a port, the pane shows an
  `ERROR` message carrying the root-cause text. Every failure path — including a throw while the
  command line is being built, and a rejected target-resolution promise — is routed to that card
  rather than leaving the pane on *"Starting ZK preview server…"*.
  — `PreviewResult.error`, `startGuarded`, `wireResolveOutcome`

### 2.3 Target resolution (off the EDT, inside a read action)
- **FR-6 (module)** The module is found via `ProjectFileIndex.getModuleForFile(zulFile)`.
- **FR-7 (classpath)** The handoff classpath is assembled by
  `ZulPreviewServerService.launcherClasspath` in this order, from
  `OrderEnumerator.orderEntries(module).recursively().runtimeOnly().withoutSdk().classes()`:
  1. every **library jar** — that enumeration filtered to existing regular *files*
     (`filterLibraryJars`), ZK or not (ZK needs non-ZK-prefixed deps such as `slf4j-api`);
  2. every **compiled-output root** — the *directories* of the same enumeration re-run with
     `.productionOnly()` (`filterOutputDirectories`), so the project's own classes resolve where
     the page itself names them: `<zscript>`, `use="user.X"`, custom EL functions. `productionOnly`
     is what keeps `target/test-classes` off the render classpath; the wider enumeration is kept
     for the jars because `productionOnly` would also drop `provided`-scope ones;
  3. the module's **resource roots**, so ZK's `ClassWebResource` can resolve the project's own
     `~./` pages from `web/` on the classpath.

  The project SDK is excluded (`withoutSdk`), as is any entry that is neither an existing file nor
  an existing directory. If `module == null`, both enumerations fall back to project-level order
  entries. Isolation against user classes is **not** the classpath — it is the `UiFactory` hook
  (FR-16), which never resolves a ViewModel/Composer class name at all. Compiled output used to be
  excluded here as a second boundary; it made every `<zscript>` that names a project class abort
  the render — a page whose zscript did `new demo.data.BigList(1000)` failed *entirely*, with
  BeanShell's `Class or variable not found: demo.data.BigList` surfacing as a page-level
  `UiException` rather than as one dead statement — for no guarantee the hook does not already give.
- **FR-8 (docroot)** `DocrootResolver.resolveWithLayout` returns the docroot **and which rule
  matched** (`DocrootResolver.Layout`), in this order:

  | Layout | Rule |
  |---|---|
  | `WAR_WEBAPP` | first ancestor directory containing `WEB-INF/` or named `webapp` (case-insensitive), searched **only within the module's content roots** so an unrelated `~/webapp/…` checkout folder cannot hijack it |
  | `SPRING_BOOT_CLASSPATH` | the file sits under `<resource-root>/web/…` — the classpath `web` root, so a Spring Boot *jar* project serves the page at its production URL |
  | `CONTENT_ROOT` | nearest module content root that is an ancestor |
  | `FILE_PARENT` | the file's own parent directory |

- **FR-9 (request path)** The browser URL path is the `.zul`'s path relativized against the
  docroot — i.e. the page's real production URL.

### 2.4 Helper-JVM lifecycle
- **FR-10 (spawn)** For each distinct server key (FR-11) a single
  `zk-preview-launcher.jar` process is spawned via `GeneralCommandLine` +
  `KillableProcessHandler`:
  `java -jar zk-preview-launcher.jar --classpath-file <file> --webapp <docroot> --port 0 --parent-pid <pid> --report-*`.
  Process creation runs on the pooled executor, never on the EDT.
  — `ZulPreviewServerService.startServer`
- **FR-10a (which JVM runs the helper)** The `java` executable is the **project SDK's** VM, but
  **only when that SDK is JDK 17 or newer** (`MINIMUM_LAUNCHER_SDK`); otherwise — and when the
  project has no Java SDK at all — it falls back to the **IDE's own JRE** (`java.home`).
  The gate exists because the launcher jar is **Java 17 bytecode (class file 61.0)**: handed to an
  older project SDK it dies at main-class load with `UnsupportedClassVersionError`, *before* it can
  print a port, so the only symptom was the generic "exited before it reported a port" card. Any
  project whose SDK is below 17 hit this on its first preview regardless of ZUL content.
  Falling back is always viable, because every IDE in the supported range (`sinceBuild` 233.2) runs
  on JBR 17+, and it is safe for the project's own classes (FR-7): the fallback only happens when
  the project SDK is *older* than 17, and bytecode that SDK produced loads on a 17+ runtime.
  **Maintenance:** the launcher's `targetCompatibility` and `MINIMUM_LAUNCHER_SDK` must move
  together; `LauncherJvmVersionGateTest` locks that by reading the packaged jar's real
  `major_version` and asserting it equals `44 + MINIMUM_LAUNCHER_SDK`. Note that *lowering* the
  launcher's target instead of gating was considered and rejected: it only moves the cliff, since a
  project on a JDK 8 SDK (still common for ZK 9.x) would break identically.
  — `resolveJavaExecutable` / `canRunLauncherJar`
- **FR-11 (sharing)** One helper JVM per server key, shared by every open preview tab that resolves
  to the same key; kept alive while an open preview pane uses it (L-8). The key
  (`ZulPreviewServerService.ServerKey`) has three parts:
  - the docroot;
  - the launcher classpath: its entries, and the `signature()`, SHA-256 over each entry's
    path+size+mtime, so a dependency change forces a new server;
  - a fingerprint of the configuration files ZK reads once, at launcher start: the docroot's
    `WEB-INF/zk.xml` (#81) and `metainfo/zk/zk.xml`, `config.xml` and `lang-addon.xml` under each
    directory of the launcher classpath (#120). It hashes each file's path and content, or that the
    file is absent. A jar's copies are not in it; a changed jar moves the signature instead.

  The classpath is read before the service lock is taken (`serverFor`), because `dispose()` takes
  that lock on the EDT; only the fingerprint is read inside it. The key is read again once the
  launcher process is forked; a launcher whose key changed in between is destroyed before any pane
  gets it, and the service starts again; after three starts in all the pane shows an error. A new key with the same docroot and
  the same classpath entries stops the running launcher of the old key, whether the fingerprint or
  only the signature moved (FR-25, L-8).
- **FR-12 (teardown)** Closing a tab disposes that editor's resources (browser, listeners,
  refresh queue) via `Disposer` parenting and tells the service that its pane closed; the shared
  server keeps running while another open pane uses it, and is stopped 30 s later otherwise, unless
  a pane uses it again by then (L-8). Closing the
  project (`ZulPreviewServerService.dispose()`) kills **every** spawned process — no orphan JVMs.
- **FR-13 (bundling)** The launcher jar is bundled in the plugin **distribution** at
  `<plugin>/lib/zk-preview-launcher.jar` (`prepareSandbox`/`buildPlugin`) and located at runtime
  as a sibling of the plugin's own jar (`launcherJarNextTo`, from `PathManager.getJarForClass`). No build tool is invoked at runtime. Note the corollary: the
  plugin must be installed from `build/distributions/*.zip`, never `build/libs/*.jar` — see §6.

### 2.5 Rendering core (`zk-preview-launcher`, zero IntelliJ deps, CLI-runnable)
- **FR-14 (HTTP bridge)** A plain JDK `com.sun.net.httpserver.HttpServer` (no Jetty/servlet
  container) bound to loopback, dispatching on a fixed **8-thread daemon pool** so one hung render
  cannot freeze the other tabs sharing the JVM. It prints `PREVIEW_PORT=<n>` on stdout when bound,
  then serves: `GET *.zul` → page render; `GET *.zul?listeners=json` → the same render answered
  with the page's event listeners as JSON (for agents; schema and limits in
  `zk-preview-launcher/README.md`); `GET *.zul?bindings=json` → the page's binding problems, read
  from its page definition without a render (FR-33); `GET /zkau/web/*` → ZK-extendlet-processed JS/CSS
  resources; `POST /zkau` → a server event of a page whose controllers ran (FR-34), otherwise the empty AU envelope (`{"rid":0,"rs":[]}`); any other path →
  a regular file under the docroot, else a `404` whose fixed body lists these endpoints (a card
  for a document navigation, below).
  The command line is parsed strictly by `CommandLine`, one table of flags that also generates the
  `--help` text: an unknown flag, a missing value, a malformed value or a missing required flag
  exits `2` with the usage and a last stderr line `error: <reason>`, before `PREVIEW_PORT=` is
  printed. Any other startup failure, a `--port` already in use included, exits `1` with a stack
  trace and the same last `error: <reason>` line, the reason being the failure's class and the first
  line of its message (a ZK `UiException` with a locator spans several lines); `Main` calls `System.exit` because the non-daemon
  threads the ZK EE evaluation jars start while booting would otherwise keep the JVM alive (#139). The full contract is in `zk-preview-launcher/README.md` ("CLI contract").
  The rendered page's canvas is white: `PreviewHttpServer.withCanvasBackground` inserts
  `<style>html{background:#fff}</style>` as the first child of `<head>`. Why: ZK's layout output sets no
  background on the root elements (top-level rules are only `html{line-height:normal;…}` and
  `body{margin:0}`; every `background:#FFFFFF` is scoped to a widget body). `JBCefBrowser` paints its base
  colour from the IDE theme (dark under Darcula), which shows through wherever the page paints nothing,
  so the page looked component-white and everything else black. This reproduces the browser's white
  default. Being first in the cascade, it is overridden by any explicit background that a real page or
  theme sets. Rejected: `JBCefBrowser.setPageBackgroundColor(...)` sets an inline `document.body.style`,
  which would override a deliberately dark app, is not reload-safe, and cannot be tested headlessly.
  It is applied at the server, not in the render engines, so `RenderEngine` output stays identical to
  real ZK. Locked by `PreviewHttpServerTest`.
  — `PreviewHttpServer`
- **FR-15 (variant)** javax vs. jakarta servlet API is auto-detected by scanning
  `DHtmlLayoutServlet.class` bytecode (canonical `zk-<version>.jar` tried first), then the matching
  `JavaxRenderEngine`/`JakartaRenderEngine` drives `DHtmlLayoutServlet` / `DHtmlUpdateServlet` by
  reflection over hand-written mock servlet objects. Misdetection fails loud
  (`IllegalStateException`), never silently. — `VariantDetector`, `RenderEngineFactory`
- **FR-16 (isolation hooks)** `PreviewUiFactory` (registered via `zk.xml`
  `<ui-factory-class>`): while isolation is on (the default, and the only mode the plugin uses),
  `newComposer(...)` returns a no-op `PreviewComposer` (blocks both
  `apply="user.X"` and the auto MVVM `BindComposer` path, since ZK resolves both through the same
  call); `getPageDefinition(...)` substitutes an empty page for leaked `@name(...)` annotation
  paths. `PlaceholderInjector` then renders each unresolvable binding as its **expression text in a
  dimmed style** (merged onto any existing inline style) and synthesizes placeholder rows/nodes for
  model-bound grids/listboxes/trees — so a bound page reads as a wireframe with field names, not as
  a blank page. One property is excluded: a bound `src`, which ZK *loads* as a URI rather than
  showing — a constant literal (`src="@load('~./page.zul')"`) is unquoted and included for real,
  anything else leaves `src` unset (nothing is included), because expression text there made ZK
  seek a page literally named `'~./page.zul'` and fall through to a `RequestDispatcher` the
  headless preview has none of (issue #69).
  Each placeholder is also recorded on its element as `data-zkpreview-placeholder`
  (`<property>=<expression>` lines), for tools that read the rendered DOM; the contract is in
  `zk-preview-launcher/README.md`.
  Property changes made by these hooks (a client attribute such as the marker excepted, since the page
  assigns none of that name) must run post-composition (`PreviewComposer.doAfterCompose`,
  where `injectModels` also runs), not in a `UiLifeCycle.afterComponentAttached` callback. A style set at
  attach time does not reach the serialized page: ZK overwrites it when it assigns the component's own
  static `style` attribute, and otherwise drops it before first-paint serialization. The text
  placeholder survives only because ZK never assigns a literal for an `@load` value. Likewise, a model
  injected before a grid's explicit `<rows>` have composed makes ZK create a second rows child ("Only one
  rows child is allowed"). Prove such a change by rendering the page, not by re-reading the code.
- **FR-17 (structured failure → formatted page)** A render exception is mapped to
  `RenderError { phase, message, zulFile, line, column }` (`phase ∈ {PARSE, COMPOSE, UNKNOWN}`;
  `CLASSPATH`/`RESOURCE` are reserved and unused). `RenderResult.toJson()` remains the structured
  contract, and `ErrorPageRenderer` is its consumer: the browser receives a self-contained,
  theme-aware, HTML-escaped **error page** — phase + message, `file:line` where ZK can report it, a
  collapsed full stack trace, and a prefilled "Report on GitHub" link under which a one-line
  reminder names what the report carries and that the click only opens an editable draft
  (`ErrorPageRenderer.REPORT_HINT`, shown on both the prefilled and the clipboard path). `line`/`column` are
  best-effort: from the message for BeanShell/zscript failures; otherwise the line (no column) of
  the element ZK was creating (FR-31); absent when that element has no recorded position.
  — `ErrorMapper`, `ErrorPageRenderer`
- **FR-17a (navigation notices, #68)** A previewed page can send the pane somewhere the launcher
  does not serve: it routes only `.zul` pages, `/zkau/*` and the docroot's files. Each case gets a
  card in the error page's style (`ErrorPageRenderer`) instead of Chromium's own "page can't be found":
  - **Redirect on first paint.** `Executions.sendRedirect` from an Initiator, a zscript or a controller
    is, on an initial load, not an HTTP redirect: ZK sets an `AbortBySendRedirect` on the visualizer and
    writes a client `redirect` command. The hooks' `RedirectRecorder` (an `ExecutionCleanup` registered
    in `preview/zk.xml`) reads that reason and stores the target as an attribute of the render's own
    request; `AbstractRenderEngine` reads it after `service()`, or else a servlet-level 3xx with a
    `Location`, and returns `RenderResult.redirected(target)`. A redirect is not a failure: it is never
    retried isolated, and the controller outcome is reported as usual.
  - Not a redirect: a redirect into another window (`sendRedirect(url, "_blank")` or any window
    other than none, `_self`, `_top` or `_parent`), because the page composes fully and stays; and a
    fragment-only target (`#x`), a jump inside the page. Both render as success, as before #68.
  - `PreviewNavigation.redirectRoute` decides what the server does with a target (parsed with `URI`):
    - A target of this origin (no scheme, no authority, no leading `//`) that resolves to the
      requested page, with any query or none (`/self.zul`, `self.zul`, `?lang=en`), is not followed:
      the preview renders a page without its query string, so following would render it again and
      redirect again, even where the real app would answer `?lang=en` with a page. It gets a `200`
      card saying the page redirects to itself and naming the target.
    - Another `.zul` of this origin (path ending in `.zul`, query allowed), made only of printable
      ASCII (`0x21`–`0x7E`), is followed with a `302`, so the pane renders that page as before. The JDK
      HTTP server writes each header char as its low byte, so a non-ASCII char in a `Location` could
      turn into `/` or CR LF.
    - Any other target gets a `200` notice card naming the page and the target.
    - Both cards carry the error card's "Report on GitHub" link (the issue body carries the ZUL
      source, the environment and the target) and an `X-ZK-Preview-Redirect` header (`headerSafe`).
  - **Unrouted path.** A document navigation (`Sec-Fetch-Dest: document`) to a path nothing serves gets
    a `404` card naming the path, with a link back only when the `Referer` is an absolute `http` URL of
    this origin (the request's `Host`) whose path is a `.zul`.
    A refused path (`WEB-INF`, dotfile, `..`) reads exactly like a missing one. Any other request gets
    the plain-text `404` that lists the endpoints, so a missing image stays a broken image.
  - **Missing `.zul`.** A document navigation to a `.zul` ZK answered `404` gets a "not found in this
    docroot" card naming the path and the docroot. A non-document request (curl, an HTTP client), and
    every other status, keeps #71's plain-text line. `preview-zul.py` loads pages with Playwright's
    `page.goto`, a document navigation, so it gets the card and reads only the status.
  - Not recorded: `sendRedirect(null)` or `""`, which ZK answers by reloading the current page; the
    preview behaves as before #68 there (not measured). A redirect from an event handler happens after
    first paint, which the preview never reaches (L-1).
  — `RedirectRecorder`, `AbstractRenderEngine`, `PreviewHttpServer`, `PreviewNavigation`, `ErrorPageRenderer`
- **FR-18 (session per render)** Each `renderZul`/`resource` call gets a fresh `MockHttpSession`,
  so ZK desktops do not accumulate in one session for the JVM's life and separate preview tabs do
  not share a session. A page rendered with its controllers running keeps its session afterwards
  for server events (FR-34); every other render's session ends with the render.
- **FR-31 (ZUL line of a runtime render failure, #155)** When a render fails while ZK is creating a
  component and the exception message names no position, the structured error names the ZUL file
  and line of the element being created:
  - a failure while one element is built (its properties, its parent check; e.g. `Not unique in ID
    space` from a duplicate `id`) names that element;
  - a failure raised after the element was created names it only when the failure's stack runs
    through that component's `afterCompose` and the element declares no child elements, as an
    `<include>` whose target does not exist (`Page not found`) does;
  - an element inside an included page names the included file, as a docroot path;
  - otherwise `line` stays `null`, never guessed: an element with neither a binding annotation nor
    an ordinary un-prefixed attribute (ZK keeps `if`, `unless`, `forEach`, `apply`, `forward`,
    `fulfill`, `use` and namespaced attributes from the `NamespaceParser`s), a failure after every
    element exists (a composer, a ViewModel getter), or an element whose page is outside the docroot
    (a page from a jar; its location would be a local absolute path, which the error page puts into
    a prefilled GitHub issue). A line `ErrorMapper` parsed from the message wins.
  - an element counts as the failing one only when the exception its creation threw is in the
    reported failure's cause chain, so an element whose failure project code caught is not blamed
    for a later one.
  The line is where ZK's SAX parser reports the start tag: the line of its closing `>`. ZK's
  `ComponentInfo` keeps no source position, so the hooks collect one while ZK parses: the `ZKLOC`
  annotation ZK adds to an annotated element, else the locator of the element's first plain
  attribute, which ZK hands to every registered `NamespaceParser` (`ElementLines`, registered in the
  bundled `zk.xml`, records it and declines the attribute). `PreviewUiFactory.newComponent` tracks
  which element is being created (`CreationTrace`). Not covered: a binding that fails to evaluate
  with controllers run; ZK 9.6.0.2, 10.1.0 and 11.0.0-Beta all report it without a position, and after every element exists
  (evaluation case C3).
  — `ElementLines`, `CreationTrace`, `PreviewUiFactory`, `AbstractRenderEngine`, `MockServletContextCore`
- **FR-34 (running the project's controllers, launcher only)** The standalone launcher can be
  started with `--isolation off`; the plugin never does this. The page's own Composers and
  ViewModels then run, so bound values and model-bound rows are real instead of placeholders. This
  executes project code, so the mode is opt-in and fail-soft: when a controller throws, cannot be
  loaded or overruns its time budget, the page is rendered again isolated and served normally. Each
  `.zul` response says whether the controllers were skipped, ran, or failed, and for a failure
  names the exception and the first project source line it came from. Flags and headers are in
  `zk-preview-launcher/README.md`.
- **FR-33 (binding problems, #159)** `GET *.zul?bindings=json` reports the MVVM binding annotations
  that ZK will reject or silently ignore, without rendering the page: ZK's own parser reads the page
  into its `PageDefinition`, so annotations inside a `<template>`, in and on shadow elements
  (`<forEach>`, `<if>`, `<apply>`, a `ShadowInfo` whose content counts as `inTemplate`) and on
  elements an `if`/`unless` would skip are checked too, and no Composer or ViewModel ever runs,
  whatever the isolation mode. The parser does load the classes processing instructions name
  (`<?variable-resolver?>`, `<?xel-method?>`), so a missing one fails the check as it fails a render.
  The answer is `{"schemaVersion","controllers":"skipped","mvvm","problems":[…]}`; each problem
  carries `kind`, `file` (the requested page), `line` (`Annotation.getLocation()`), `tag`,
  `attribute`, `annotation`, `argument`, `expression` (both `null` for `missingValue`),
  `inTemplate` and `message`. Three kinds:
  - `expressionSyntax`: an argument of `@init`, `@load`, `@bind`, `@save`, `@ref`, `@command`,
    `@global-command`, `@converter`, `@validator` or `@template` that ZEL's expression builder
    rejects (a syntax error, an unknown function). The argument is compiled, never evaluated, by
    ZK CE's `BindEvaluatorXImpl` with the page's taglib and `<?xel-method?>` functions, which builds
    the expression at parse on every supported version; so no function it names is called. The
    evaluator the configuration names is not used: ZK EE's `BindEvaluatorXImplEx` (zkmax 9.6.0.2,
    10.1.0 and 11.0.0-Beta) returns a lazy expression that is parsed only on first evaluation.
  - `missingValue`: `@init`, `@load`, `@bind`, `@save`, `@ref`, `@command` or `@global-command`
    without a `value` argument; the binder then throws `loadExpr is null` (or the like) once the
    element is created. ZK's annotation parser produces this from an expression containing `=`,
    such as `@load(a += 'x')`, which it reads as a named argument. Such an annotation's arguments are
    not checked again for `expressionSyntax`.
  - `misplacedAnnotation`: `@command`/`@global-command` on an attribute that is not an event, or
    `@init`/`@load`/`@bind`/`@save`/`@ref` on an event attribute. The binder handles each kind on
    one side only (`AnnotateBinderHelper.processComponentBindings0`, which tests an event as `on`
    followed by an upper-case letter) and silently ignores the other.
  - `multipleValues`: a binding annotation, on the side the binder handles, whose `value` holds
    more than one string. ZK's annotation parser files an unnamed argument and a named `value=`
    argument under the same key (`AnnotationMap.AnnotImpl.addAttribute` concatenates them), so
    `@command('save', value=item)` holds two; the binder's `AnnotationUtil.testString` then throws
    `only allow one string of @command` once the element is created. The check calls that same
    method, so its rule and message are the binder's. Several unnamed arguments alone
    (`@command('save', item)`) are not reported: the parser keeps only the last, so the page
    definition holds one value and the earlier ones are gone before the check could see them.
  `mvvm` is `false`, with no problems, when the page carries none of these annotations. A page ZK
  cannot parse is answered with the structured failure body, as a failed `?listeners=json` render
  is; a missing page with the same `404`. Without zkbind on the classpath that includes every page
  with an annotation: ZK's parser reads the binder's init attribute, which only zkbind configures
  (`Parser`, measured on ZK 9.6.0.2, 10.1.0-jakarta and 11.0.0-Beta), so a render of it fails too. An `<include>`d page is
  not read: request it on its own. The rest of the proposed FR-33 (a per-binding listing,
  `templateNotFound`, evaluated values) stays in [zul_preview_proposals.md](zul_preview_proposals.md).
  Why: pages written by AI agents shipped all three kinds inside an empty list's `<template>`,
  where no first paint reaches them. The shipped endpoint was run over 143 distinct annotated
  pages (19 from cleanroom agent output, 124 from the zkbooks reference apps) on ZK 9.6.0.2 and
  11.0.0-Beta with EE jars and 10.1.0-jakarta CE: 136, 137 and 110 pages parsed (the rest name
  classes or components outside those jars), and each version reported the same 16 problems in 4
  agent pages, all real, with no false positive.
  — `BindingCheck`, `BindExpressions`, `AbstractRenderEngine.checkBindings`, `PreviewHttpServer`
- **FR-34 (server events with `--isolation off`)** A page rendered with its controllers running
  keeps its session and desktop, and `POST /zkau` naming that desktop (`dtid`) is processed by ZK's
  own `DHtmlUpdateServlet` in that session with the controllers running: a click or a change runs
  the Composer's `@Listen` or the ViewModel's `@Command`, and ZK's response, with its headers, goes
  back to the browser. The page carries `X-ZK-Preview-AU: live`. Everything else is unchanged:
  an isolated render, a listing, a redirect, a failed render and a controller failure's isolated
  retry end their session as before, and an event for a desktop that is not live gets the empty
  envelope. Details:
  - **`ZK-SID` must reach the browser.** The client sends a sequence id with each request and
    advances it only when the response carries it back; without the header ZK answers the next
    request as a resend of the previous one, so a second click changes nothing (measured: a
    two-click `@Command` counter stayed at 1).
  - **No `Accept-Encoding`** is passed to the update servlet: unlike the layout servlet it is not
    given `compress=false`, and nothing would carry a gzip `Content-Encoding` back.
  - **Capped at 8 live desktops** (`AbstractRenderEngine.LIVE_DESKTOP_LIMIT`); the oldest render's
    session is ended past it, as a container ends an expired one (#142 timers included).
  - **Settle signal for callers:** the `POST /zkau` response, then `!zAu.processing()`. Waiting for
    `!zAu.processing()` alone ends before the client has sent the request (measured with
    Playwright, 20 clicks: 20 stale reads alone, 0 with the response wait first).
  - A controllers attempt that exceeded `--controller-timeout` and finished later, after its
    isolated retry was served, still keeps its desktop: no browser holds it, and it only takes one
    of the 8 places until newer renders push it out.
  - Not covered: a time budget for an event handler (a hung one holds an HTTP thread), server
    push, file upload.
  Why: agents writing ZUL pages could see only the first paint, while most remaining defects of
  their pages were in states after an interaction (a stale error message, counts that ignore a
  filter). Measured on ZK 9.6.0.2, 10.1.0-jakarta and 11.0.0-Beta: a `@Listen` click and change and
  a two-click `@Command` update the page; isolated renders and controller-failure fallbacks stay inert.
  — `LiveDesktops`, `AbstractRenderEngine.au`, `PreviewHttpServer.handleAuPost`, `ServerEventsTest`
- **Proposed endpoints.** Launcher features that are specified but not implemented yet
  (`?error=json`, `?wires=json`, `?tree=json`, the rest of `?bindings=json`) are kept in
  [zul_preview_proposals.md](zul_preview_proposals.md), not here, so this section lists only what the
  launcher does today.

### 2.6 Refresh
- **FR-19** A `MergingUpdateQueue`-debounced (300 ms) `BulkFileListener` reloads the browser on VFS
  **content-change** events, i.e. after the file is **saved to disk**. Unsaved in-editor edits do
  not refresh. The reload is `CefBrowser.reload()`, **not** `loadURL(previewUrl)` — the URL changes
  only when the preview moves to a new launcher (FR-25), so between such moves the latter was a
  same-URL navigation, which Chromium may answer from its own cache (see FR-19a).
- **FR-19a (a refresh must show the current file — three caches, all defeated)** "Refresh on save
  only" makes any stale layer *permanent*: nothing later arrives to correct the pane, so every cache
  between the file on disk and the painted pixels has to be disarmed. Each of the three below
  reproduces the same symptom on its own — the preview silently keeps showing the previous edit.

  | Layer | Behavior | How it is defeated |
  |---|---|---|
  | ZK's page-definition cache (`ResourceCache`) | Re-validates an entry against the file's `lastModified` only after a **check period** (default **5 s**); inside that window it returns cached HTML without touching disk | `AbstractRenderEngine` sets `org.zkoss.util.resource.checkPeriod=-1` during bootstrap, before ZK lazily builds the cache |
  | The browser's HTTP cache | The rendered page carried no `Cache-Control`/`ETag`/`Last-Modified`, so Chromium replayed its stored copy | `PreviewHttpServer` sends `Cache-Control: no-store, no-cache, must-revalidate` + `Pragma: no-cache` on the rendered page **and** the error page |
  | Same-URL navigation | `loadURL` on an unchanged URL need not revalidate | `reload()` (FR-19) |

  Three constraints that are easy to undo by accident:
  - **`checkPeriod` cannot move into the bundled `preview/zk.xml`** — ZK's `ConfigParser` parses
    `<file-check-period>` as `POSITIVE_ONLY`, so the disabling value is unrepresentable there. It is
    set only when the property is absent, so an explicit `-D` on the standalone CLI still wins, and
    it lives in the engine bootstrap rather than `Main` so the CLI, the plugin and the tests behave
    alike.
  - **Non-positive disables the *window*, not the cache.** ZK still keeps the entry and still
    compares `lastModified`; the cost is one `File.lastModified()` stat per request, not a re-parse
    of an unchanged file.
  - **`no-store` is scoped to the page.** `/zkau/web/*` stays cacheable — those are ZK's static
    JS/CSS (a ~1.6 MB `zk.wpd` among them) and re-fetching them on every save would slow every
    refresh.

  The reason this reads as "the preview works, then randomly stops": `ResourceCache` drops an entry
  whose load threw, so a page that **failed** to parse is never cached. Fixing a broken ZUL always
  appears to work — that render is what populates the cache — and it is the *next* edit that
  silently does not. Anyone editing slower than the check period never sees it at all.

  A stale JCEF cache entry already on disk needs no clearing: entries are keyed by URL and the
  preview port is new every session, so a restarted IDE cannot hit one.

### 2.7 Failure reporting
- **FR-20 (two assemblers, one label contract)** Both report paths emit the same label set in the
  same order — plugin-side `PreviewIssueReporter` for the "cannot display preview" cards, and
  launcher-side `Main.reportEnv` → `ErrorPageRenderer` for actual render failures:

  ```
  Plugin:  ZKIdea 2.0.0
  IDE:     IntelliJ IDEA 2024.3 (IU-243.1)
  OS:      Mac OS X 15.7.3
  JDK:     17.0.4.1
  Build:   Maven | Gradle | none          ← BuildSystemDetector (external-system id)
  Layout:  WAR webapp | …                 ← DocrootResolver.Layout (FR-8)
  Servlet: jakarta | javax                ← launcher-detected; absent on plugin-side cards
  ZK jars: zk-10.1.0-jakarta.jar, …  [30 classpath entries]
  ```

  The plugin passes its facts across the module boundary as `--report-plugin` / `--report-ide` /
  `--report-build` / `--report-layout` / `--report-zkjars`; the launcher fills in OS/JDK (of the
  *render* JVM, deliberately) and the detected variant. The flag names are locked by
  `ReportArgumentsTest` on the plugin side and `ReportEnvTest` on the launcher side, because a
  rename on one side only would make the launcher refuse the unknown flag (exit `2`), so every
  preview would fail to start.
- **FR-21 (why those fields)** The ZK-jar line is the direct answer to "how was ZK loaded" — it
  shows version, CE vs EE, and a **missing** transitive as an absence (the documented
  `zkex`/`CometServerPush` failure is exactly that shape). The layout line explains
  include/`~./`/"page not found" failures. Build tool is secondary — the render path never reads
  `pom.xml`/`build.gradle`, so Maven and Gradle take byte-identical code paths; it matters only for
  reproduction and for spotting a hand-configured project.
- **FR-22 (budget & privacy)** Body pre-cap 6000 chars, the real guarantee applied to the
  **encoded** URL (8000 chars) so dense markup cannot silently break the link; over-long launcher
  reports are handed off via the **clipboard** so nothing is truncated. ZK jar **file names** only —
  never paths, never non-ZK dependencies — and the docroot **kind**, never the docroot path.

### 2.8 In-pane debugging (preview context menu)

- **FR-23 (View Rendered HTML)** The pane's context menu drops CEF's built-in **View Source** entry
  (`MENU_ID_VIEW_SOURCE`) and adds **"View Rendered HTML"**, which opens the browser's **live DOM**
  as a read-only `LightVirtualFile` editor tab (`<name>-rendered.html`); each invocation closes the
  previous dump rather than stacking tabs. — `PreviewContextMenu`, `ZulPreviewFileEditor`

  Three constraints behind that shape:
  - **CEF's own item is unfixable from plugin code.** It is handled natively below the Java layer
    and routes into Chromium's open-source-in-a-new-tab path; an embedded browser in an editor split
    has no tab strip, so the request is dropped silently. `CefBrowser.viewSource()` is the same dead
    end. Removing it beats leaving a menu item that visibly does nothing.
  - **The command id must be `MENU_ID_USER_FIRST`, never `MENU_ID_USER_LAST`.** This handler shares
    the browser's `JBCefClient` with IntelliJ's `DefaultCefContextMenuHandler`, which claims
    `MENU_ID_USER_LAST` for its DevTools item; colliding would silently shadow FR-24.
    `PreviewContextMenuTest` pins it.
  - **The dump is the live DOM by design, not the response bytes.** For a ZK page those differ
    completely — the response is mostly a `zkmx([…])` bootstrap the client engine expands into DOM —
    so only the DOM answers the question the feature exists for: *is the component missing, or
    present but hidden?* The `getSource` visitor fires on a CEF thread, so the EDT hop lives in
    `ZulPreviewFileEditor`, keeping `PreviewContextMenu` headlessly testable.

  Two smaller choices, both easy to undo by accident:
  - **An editor tab, not a dialog.** DOM markup can be megabytes on a single line, which `JTextArea`
    lays out very badly; an editor brings HTML highlighting and Ctrl+F for free.
  - **`LightVirtualFile` is safe to ship** despite its `com.intellij.testFramework` package — it
    resolves from `lib/util-8.jar`, a core runtime jar present in every IDE, **not** from
    `testFramework.jar` (which is not shipped to end users). Verified by scanning the distribution;
    getting this wrong is a `NoClassDefFoundError` for every user.
- **FR-24 (Open DevTools)** The browser is built with `setEnableOpenDevToolsMenuItem(true)`, adding
  IntelliJ's DevTools entry (Elements / Console / Network) — the only thing that shows a JS error or
  a 404 on a `/zkau/web/*` asset, neither of which any source view reveals. It costs nothing until
  clicked; clicking spawns a second (DevTools frontend) browser in a `HIDE_ON_CLOSE` dialog, so
  closing that dialog does not free it — it lives until the preview tab disposes the parent browser.
  Roughly 100–200 MB RSS while open. No privacy concern: the frontend loads from `devtools://`
  resources bundled in CEF, with no network access. One known environment caveat — JCEF DevTools has
  historically been unreliable under **off-screen rendering**, which `JBCefBrowser` takes from the
  registry key `ide.browser.jcef.osr.enabled`, so it may misbehave on setups that force OSR on.

### 2.9 Project `WEB-INF/zk.xml` (#81)

The preview applies the rendering settings of the docroot's own `WEB-INF/zk.xml`, so a preferred
theme, a `<theme-uri>` stylesheet or `<embed>` content shows as in the running app. Distilled from
a survey of ZK's `ConfigParser`, `Devices` and every library-property reader (ZK 9.6 / 10 / 11).

- **FR-25 (two files)** ZK reads two configuration files at bootstrap, both served by
  `MockServletContextCore`, after the classpath `metainfo/zk/zk.xml` files:
  - `/WEB-INF/zk.xml`: only the allow-listed settings of the project's file (`ProjectZkXmlOverlay`),
    or an empty `<zk/>`.
  - The bundled `/preview/zk.xml` (the isolation hooks), served at
    `MockServletContextCore.ISOLATION_HOOKS_PATH`. `AbstractRenderEngine` names that path in the
    system property `org.zkoss.zk.config.path`, always overwriting it. `WebManager` parses the
    config path after `/WEB-INF/zk.xml` and in its own try block (checked with `javap` on ZK
    8.0.5, 8.6.4, 9.6.0.2, 9.6.6 and 10.1.0-jakarta-Eval). So the hooks win every setting they share
    with the project, and a project file ZK's parser rejects is logged and skipped without taking
    the hooks along.
  - A classpath `metainfo/zk/zk.xml` from a project directory (a compiled-output or resource root,
    FR-7) gets the FR-26 filter too (#116), and so does a project directory's
    `metainfo/zk/config.xml` (#118). ZK finds these files through the thread context class
    loader, `ScopedZkClassLoader`, which hands ZK a filtered temp copy (`ClasspathZkXml`) in place
    of each one with a `file:` URL (checked with `javap` on ZK 8.0.5 and 9.6.0: `ClassLocator`
    enumerates through the context loader's `getResources`). One inside a jar, ZK's own included,
    passes unchanged. `config.xml` shares the `zk.xml` format: ZK 10's
    `ConfigParser.parseConfigXml` ignores the root's name and reads each kept element with the
    sub-parser `zk.xml` uses (`Devices.add`, `parseSystemConfig`, `parseClientConfig`,
    `parseLibProperty`); it never reads `<desktop-config>` there, so that one is kept but inert.
  - A project directory's `metainfo/zk/lang-addon.xml` gets its own allow-list (#118,
    `ProjectLangAddonOverlay`), through the same loader: its `<addon-name>`, `<language-name>`,
    `<depends>`, each `<component>` with its whole subtree, `<component-extends-language>` (it only
    names a language definition ZK looks up), `<javascript>`, `<javascript-module>`,
    `<stylesheet>`, `<zscript>` (it runs only on a page whose own zscript runs; see the residual
    risks below), and each `<library-property>` FR-26 keeps from a `zk.xml`: the same keys and the
    same shape check, through the same code (`ProjectZkXmlOverlay.keptLibraryProperty`). ZK reads
    it with the parser it uses for `zk.xml` (`DefinitionLoaders.parseLang` calls
    `ConfigParser.parseLibProperty`; checked with `javap` on 9.6.6 and 10.1.0-jakarta-Eval), and a
    malformed one would throw there and cost the rest of the add-on, its components included.
    Everything else is dropped: `<message-loader-class>` (instantiated while ZK loads the add-on),
    `<version>` (its `version-class` is initialised), any other `<library-property>`,
    `<system-property>`, the template, `renderer-class`, `dynamic-tag` and `strict`
    elements, and the file's processing instructions (a `<?taglib?>`). A file without a non-empty
    `<addon-name>` is left out with a `[zk-preview]` stderr line, like a classpath `zk.xml` without
    `<config-name>`; FR-28's parse rules apply. A `<component>` without a non-empty
    `<component-name>` is dropped the same way and the rest of the file kept: in an add-on without
    `<depends>`, ZK's `ClassLocator.checkCompDenpendency` reads every component's name while it
    orders the add-ons, outside any try in `DefinitionLoaders.load0`, so the null name aborts every
    classpath add-on, ZK's own included. Measured with `ProjectZkXmlTest` T13: on 10.1.0-jakarta the
    `NullPointerException` failed the bootstrap; on 9.6.0.2, which has the same method (`javap`),
    the page then failed on the project's undefined component.
    A `<zscript>` whose `language` attribute is present but empty is dropped the same way:
    `DefinitionLoaders.parseLang` throws on it (a blank or absent one passes, so both are kept),
    and it parses `<zscript>` before `<component>`, so the add-on's components would be lost.
    `ProjectZkXmlTest` T13 checks that the components still render. These are the only shapes
    checked in a `lang-addon.xml`: `<addon-name>`, `<component-name>`, each kept
    `<library-property>` (FR-26's shape check) and the zscript `language`. Other kept elements in a
    shape ZK's parser throws on, such as a `<stylesheet>` with neither `href` nor content or a
    `<javascript-module>` without `name` or `version`, are passed through as in a real ZK app, where
    `DefinitionLoaders` logs the error and loses the rest of that add-on; FR-28's drop rule covers
    only the checked shapes here.
    A component's `<component-apply>` composer is resolved at render time through the isolation
    hooks' `UiFactory`, so while isolation is on it does not run either.
  - A project directory's `metainfo/zk/lang.xml` gets the same treatment (#143,
    `ProjectLangXmlOverlay`): ZK's `DefinitionLoaders.parseLang` reads it with the method it uses
    for an add-on, so the copy keeps the language's `<language-name>`, `<device-type>`,
    `<namespace>`, `<extension>` and `<depends>`, and the add-on's kept body under the same checks
    (through the same code), plus `<case-insensitive>`, `<native-namespace>` and the first
    `<label-template>` and `<dynamic-tag>`, which name no class (`parseDynamicTag` reads only the
    tag's `<component-name>` and `<reserved-attribute>`s; same method in the 8.0.5, 9.6.6 and
    10.1.0 sources). The classes ZK creates or loads while it loads the
    language are replaced by the ones ZK's own languages name, so the language, its
    components and its templates still work: `<renderer-class>` by `org.zkoss.zul.impl.PageRenderer`
    (zul jar), and a `<macro-template>`, `<native-template>` or `<shadow-template>`, if the file has
    one, by one naming `org.zkoss.zk.ui.HtmlMacroComponent`, `HtmlNativeComponent` or
    `HtmlShadowElement` (zk jar; all four classes checked with `unzip -l` in the 8.0.5, 9.6.0.2,
    9.6.2, 10.1.0 and 10.1.0-jakarta jars). The exception is a class that exactly equals one ZK's
    own `lang.xml` files name, which is kept: the renderers `org.zkoss.zul.impl.PageRenderer`,
    `org.zkoss.zhtml.impl.PageRenderer` and `org.zkoss.zml.impl.PageRenderer`, the message loader
    `org.zkoss.zul.impl.ZulMessageLoader`, the macro and native classes `HtmlMacroComponent`,
    `org.zkoss.zml.XmlMacroComponent`, `HtmlNativeComponent` and `org.zkoss.zml.XmlNativeComponent`,
    and the shadow class `HtmlShadowElement` (a fixed list, not "any `org.zkoss.*` class"; the
    zul, zhtml, `org.zkoss.zk.ui` and `org.zkoss.zul.impl` ones checked with `unzip -l` in the
    8.0.5, 9.6.0.2, 9.6.2, 10.1.0 and 10.1.0-jakarta jars, the `org.zkoss.zml` ones only in the
    10.1.0 zml jar, the only zml jar of those releases available locally). Why: a project that
    copies one of ZK's own languages (e.g. zul's `xul/html` `lang.xml`) replaces it, because ZK keeps
    the later loaded of two languages with one name (`LanguageDefinition`, "Replicated language
    ... overriden"), and the plugin puts the project directories last on the launcher classpath;
    with the stock renderer and no message loader the copy would drop `msgzul` from `zul.lang.wpd`
    (measured with a copy of the zul lang.xml and the project directory last: 1498 bytes of
    `zul.lang.wpd` without the exact-match rule, 4825 with `msgzul`), and a copy of zhtml's or zml's language would get zul's renderer or the Html*
    templates. The `xml` device exists only when the zml jar (ZK EE) is on the classpath: without
    it a project `lang.xml` for `<device-type>xml</device-type>` stops the launcher at startup with
    `DeviceNotFoundException: xml not found.`, as the project's own app does without zml, so
    the launcher passes such a file through. Without the macro template a `<macro-uri>` component
    stops ZK's bootstrap ("Macro not supported"), and without the native template a page in the
    language fails on `xmlns:n="native"`. A `<version>` keeps only its `<zk-version>`:
    `ConfigParser.checkVersion` compares it before it reads `version-class` and needs no class, so ZK
    still skips a language that needs a newer ZK; the `version-uid` check is lost, since it needs
    the class initialised. So a stale `lang.xml` whose `version-uid` no longer matches its
    `version-class`'s `UID`, which the project's own app skips ("version not matched"), is loaded
    in the preview, and its language and components exist there. Dropped as in an add-on
    (except the kept classes above): `<message-loader-class>`, `version-class`, `<system-property>`, `treebuilder-class` (ZK then
    uses its default tree builder) and the processing instructions. Unlike an add-on, a `lang.xml` ZK refuses stops the launcher
    (`DefinitionLoaders.load0` rethrows), so a file without a non-empty `<language-name>`,
    `<device-type>`, `<namespace>` or `<renderer-class>`, or without at least one non-empty
    `<extension>`, or with one that is not only letters and digits, is left out as a whole with a
    `[zk-preview]` stderr line (checked against ZK 10.1.0's source). So is a file whose
    `<device-type>` is not one ZK's own jars define: `ajax` (zk jar) or `xml` (zml jar), the only
    `<device-config>` with a `<device-class>` in ZK's `metainfo/zk/config.xml` files (checked in the
    8.0.5, 9.6.6 and 10.1.0 sources of zk and zkcml; with `unzip`, `ajax` in those releases' zk jars
    and `xml` only in the 10.1.0 zml jar, the only one of those releases available locally). Any
    other device type exists only through a project's `<device-class>`, which the preview never
    creates (FR-26 and #118 drop it), so ZK's `LanguageDefinition` would throw
    `DeviceNotFoundException` and stop the launcher even where the project's own app starts. The
    cost: a language for a custom device that a dependency jar's `config.xml` defines is left out
    too, although that jar's device would exist in the preview. A `<label-template>` without a
    non-empty `<component-name>` and `<component-attribute>`, or a `<dynamic-tag>` without a
    `<component-name>` element (an empty one passes `IDOMs.getRequiredElementValue`), which ZK
    refuses the same way, is left out with a stderr line. A kept element in another shape ZK throws
    on (a namespace another language has, a `<stylesheet>` with neither `href` nor content) still
    stops the launcher, as it stops the project's own app. `ProjectZkXmlTest` T14 checks that a
    lang-addon component in the project's language, a component the `lang.xml` itself defines, a
    `<macro-uri>` component, and text, native and undefined (dynamic-tag) elements on a page in
    that language still render, that a `lang.xml` needing a newer ZK is skipped by ZK's own check
    and not by the launcher, and that one for a project device type is left out while pages still
    render.
  - Some files are not handed out from a project directory at all (#143), by the same loader:
    - logback's configuration files (`logback-test.scmo`, `logback.scmo`, `logback-test.xml`,
      `logback.groovy`, `logback.xml`; the names logback 1.2 to 1.5 looks up), whose appenders
      logback creates when ZK first logs. Without one logback uses its default console
      configuration (about 80 DEBUG lines on stdout), as for a project that has none.
    - log4j2's files: every root-level name that starts with `log4j2` and ends with `.properties`,
      `.yaml`, `.yml`, `.json`, `.jsn` or `.xml` (the configuration files, also the
      `log4j2-test<context>` and `log4j2<context>` names, and `log4j2.component.properties`, whose
      keys can name classes), `META-INF/log4j-provider.properties` (it names a
      `LoggerContextFactory`) and `META-INF/org/apache/logging/log4j/core/config/plugins/Log4j2Plugins.dat`
      (log4j2 loads every class it lists and creates every `ConfigurationFactory` and `Lookup`
      plugin, with or without a configuration file). Without them log4j2 uses its default
      configuration: errors only, to the console. Names checked on log4j 2.19.0.
    - log4j 1.x's `log4j.xml` and `log4j.properties`. Without them log4j 1.x prints three
      `log4j:WARN No appenders could be found` lines on stderr and logs nothing. Checked on 1.2.17.
    - every `META-INF/services/*` file, whose providers a `ServiceLoader` creates (ZK's idom
      `SAXBuilder` asks the JDK for a `SAXParserFactory` through the context loader while ZK
      starts, and logback looks up `Configurator` providers).

    The plugin finds the port by scanning every stdout line, so the extra or missing log lines do
    not matter to it. A jar's copy of these files, and of the filtered ones above, passes
    unchanged, also when the directory comes first on the classpath. Other logging libraries'
    files (`commons-logging.properties`, slf4j-simple's `simplelogger.properties`) are not
    covered, and neither is a jar's `log4j2.xml` whose `packages=` makes log4j2 scan a project
    directory's classes, nor the `log4j-test.*` and `log4j<context>.*` names log4j2 also reads
    through log4j-1.2-api when `log4j1.compatibility` is on (read from source, not measured).
  - After bootstrap the engine checks that ZK registered the hooks' `PreviewUiFactory` and refuses
    to start otherwise. A `metainfo/zk/zk.xml` or `metainfo/zk/config.xml` inside a dependency
    jar is still applied unfiltered, and a library property set there outranks the system
    property, so it can move the config path; the check turns that into a failed launch instead of
    a render without isolation.
  - **Read once, followed by the open pane (#81, #120).** ZK reads `WEB-INF/zk.xml` and the
    project directories' classpath files once, when the launcher starts, so an edit shows only in a
    new launcher. The pane follows every file in the server key's fingerprint (FR-11), existing or
    not, which a project `lang.xml` is not: an edit to it shows only once a new launcher starts for
    another reason (L-15). For the fingerprinted files: a write, create, delete, rename, move or copy of the file or of a directory above it
    prepares the preview again. So does every build the IDE runs (Build Project, Build Module,
    Rebuild, and the build before a run, debug or test configuration; `ProjectTaskListener.finished`,
    whatever its outcome), because a build need not refresh the VFS under its output roots. A goal
    run from the Maven tool window probably sends no such event (not checked). A pane that has not
    prepared yet (never shown, #73) ignores builds. A re-prepare with unchanged files and classpath
    entries reuses the running launcher and reloads the page, after a build too: a page that named
    a class the build has only now compiled then renders (inferred: `ScopedZkClassLoader` keeps no
    record of a class it did not find). A changed file or classpath entry gives a new key and a new
    launcher, whose page the pane loads. The launcher of the old key stops at once when it has the
    same classpath entries, and otherwise once no open pane uses it (FR-11, L-8).
  - **Which copy applies.** A project usually holds two copies of such a file: the source in a
    resource root and the built copy in the output root. ZK keeps one file per `<config-name>`
    (per `<addon-name>` for `lang-addon.xml`): the one its class loader lists last
    (`ClassLocator.getDependentXMLResources`). The resource roots come after the output roots on
    the launcher classpath (FR-7), so a saved source copy applies at once, before any build
    (not for `lang.xml`, which the pane does not follow).
    Measured for `zk.xml` and `config.xml` on ZK 9.6.0.2 and 10.1.0-jakarta (`ProjectZkXmlTest`
    T12) and with the packaged launcher on a copy of `manual-test-springboot` given a
    `metainfo/zk/zk.xml`; for `lang-addon.xml` inferred,
    since `DefinitionLoaders` reads it through the same method.
- **FR-26 (allow-list)** Kept, everything else dropped, in `WEB-INF/zk.xml` and in a project
  directory's classpath `metainfo/zk/zk.xml` and `metainfo/zk/config.xml` alike (a
  `lang-addon.xml` has its own list, FR-25, and keeps library properties by this one):
  - **Elements:** `desktop-config/theme-uri`, `desktop-config/disable-theme-uri`,
    `device-config/device-type` + `embed`, `client-config/data-handler`,
    `system-config/label-location`.
  - **Library properties:** `org.zkoss.theme.preferred`, `org.zkoss.theme.marble.brand` and
    `.density`, `org.zkoss.zul.theme.browserDefault`, any `<component class>.mold`,
    `org.zkoss.zul.css.flex`, `org.zkoss.zul.nativebar`, `preserve-all-blank`, the
    `{grid,listbox,tree}.autohidePaging` and `{grid,listbox}.responsive[.columns]` keys,
    `org.zkoss.zul.daterangebox.separator`, `org.zkoss.zul.numberFormat`, and the label charset and
    location keys. The `<list>` and `<appendable>` forms are kept as written.
  - **Label locations** must be docroot paths: no URL scheme, no `~./`, no `..`. ZK reads them
    through the mock context, which confines them to the docroot.
  - **Classpath files only:** `<config-name>` and `<depends>`, as written. ZK's `ClassLocator`
    names and orders the classpath files by them before parsing any, and `ConfigParser` skips them.
    A classpath file without a non-empty `<config-name>`, or one FR-28 would ignore, is left out of
    the enumeration rather than kept empty: ZK's `XMLResource` throws on it, which aborts every
    classpath `zk.xml`, ZK's own theme setup included. Its problems go to stderr only, as
    `[zk-preview]` lines naming the file, not to the notice bar. A copy that
    cannot be written (a full disk) leaves the file out the same way.
- **FR-27 (why the rest is refused)**
  - *It names or loads a class.* At least 14 library properties name a class ZK instantiates at
    startup or render time (for example `org.zkoss.ui.script.ScriptErrorListener.class`,
    `org.zkoss.util.resource.LabelLoader.class`, `org.zkoss.bind.appConverters`), as do every
    `*-class` element, `<listener>`, `<error-page>` (its `exception-type`), `<device-class>`,
    `<xel-config>`, `<zscript-config>` and `<language-config>` (a lang-addon can load component,
    renderer and message-loader classes and carries its own library properties; a project
    directory's classpath `lang-addon.xml` is filtered since #118 and its `lang.xml` since #143,
    FR-25). Any of them
    would run project code behind the isolation hooks. That is why the list is an allow-list: a
    deny-list misses keys, and `<FQCN>.mold` alone has no fixed set.
  - *It would bypass the filter.* `<system-property>` reaches every library property, because
    `Library.getProperty` falls back to the system property of the same name;
    `org.zkoss.zk.config.path` loads a second, unfiltered file.
  - *The launcher owns it.* `org.zkoss.util.resource.checkPeriod`, `file-check-period` and the
    cache keys decide whether a saved edit shows, so the project cannot change them.
  - *It makes the preview worse or does nothing there.* `org.zkoss.zul.include.mode=defer` routes
    `<include>` through a request dispatcher the preview lacks; `org.zkoss.web.util.resource.dir`
    could also serve project `.wpd` files, whose `<function>` calls Java; session, timeout, AU,
    server-push and CSP settings never show in a first paint.
- **FR-28 (fail closed, with a notice)** A file that does not parse, declares a DOCTYPE (refused, so
  no external entity is fetched) or is not XML 1.0 is ignored as a whole. The kept part is written as
  XML 1.0, where a character an XML 1.1 file may hold (`&#1;`) is illegal. A kept element in a shape
  ZK's parser throws on (a `<library-property>` without a name or with both `<value>` and `<list>`, a
  `<device-config>` without a device type, a `<data-handler>` without a name or script) is dropped:
  ZK abandons the rest of the file at the first such element, so one bad element would silently cost
  the project's later settings. The file is read as bytes, so a byte order mark or a declared
  encoding works as in ZK. It is parsed and written with the JDK's built-in XML factories
  (`newDefaultInstance`), never one a project jar registers on the context class loader, whose
  code would otherwise run while the untrusted file is read. Each problem puts a dismissible notice
  bar at the top of the page (the error page included) and one `[zk-preview]` line on stderr.
- **Risks kept on purpose.** `<embed>` and `<data-handler>` put project-written HTML and JavaScript
  into the page. The isolation guarantee covers the JVM only, so this does not break it, but that
  script runs in the preview pane like any page script. A `theme-uri` may use `~./` and EL; both
  read data (CSS from the classpath), not code.
- **Residual risks of the kept `lang-addon.xml` part (#118)**, and of the same elements kept in a
  `lang.xml` (#143).
  - A kept `<javascript package>` or a component's `widget-class` makes the pane fetch the
    project's `.wpd` for that package, and a `.wpd`'s `<function>` can call Java (the route FR-27
    cites for `org.zkoss.web.util.resource.dir`).
  - A kept `<component-class>` is loaded while ZK loads the add-on. ZK 10 loads it without
    initialising it (`Classes.forNameByThread(name, false)`, ZK-5257); ZK 9.6 calls the
    one-argument `forNameByThread`, which is `Class.forName(name, true, loader)`, so there the
    class's static initialiser runs at bootstrap (checked with `javap` on 9.6.0.2, 9.6.6 and 9.6.7;
    10.0.0 and 10.1.0-jakarta-Eval pass `false`). Rendering a page that uses the component runs
    its code anyway, as for `use=` (§6).
  - A kept `<component>` can name an existing component, so project code runs at render on a page
    that names no project class. It can set a class-name property on a stock component (an
    `itemRenderer` on `listbox`, a `rowRenderer` on `grid`, which ZK instantiates with
    `Classes.newInstanceByThread` when it applies the property), or redefine a stock component with
    a project `<component-class>`. Like `use=`, this runs at render time, not at bootstrap, and is
    accepted on the same terms (§6). `ProjectZkXmlTest` T13 redefines `div` with a canary class: on
    9.6.0.2 and 10.1.0-jakarta, ZK asks for the class while it loads the add-on and again when it
    renders a page that holds only `<div/>`.
  - A kept `<zscript>` runs when a page whose own zscript runs renders, like `use=`, and is
    accepted on the same terms (§6): such a page can already run any code. ZK keeps it as the
    init script of its zscript language (Java unless its `language` attribute names another) and
    runs it when a page creates its interpreter for that language (`PageImpl.getInterpreter`),
    not at bootstrap and not on a page without zscript in that language. Measured on
    9.6.6 and 10.1.0-jakarta-Eval: it ran neither after bootstrap nor on a page with only EL and a
    binding, once on a page with a `<zscript>` block, and not again when the first page was rendered
    once more. `ProjectZkXmlTest` T13 checks this with the probe in a project directory; a one-off
    run with the same probe in a jar, which reaches ZK unfiltered, gave the same result before the
    filter kept `<zscript>`. Inferred from ZK's source, not measured: it runs once per rendered page whose zscript
    runs, and an `each-time="true"` one each time that page's interpreter runs a script
    (`GenericInterpreter`).

---

## 3. Does it require a Maven or Gradle project?

**No.** The preview never runs `mvn`/`gradle` and never reads `pom.xml`/`build.gradle`. It reads
only **IntelliJ's resolved project model** — the module and its attached library dependencies — via
`OrderEnumerator`.

What the feature actually requires is two model facts, regardless of how they got there:

1. The `.zul` belongs to an IntelliJ **module** (`getModuleForFile` ≠ null; a project-level
   fallback exists but is weaker), and
2. that module's **resolved runtime classpath contains the ZK jars** (as IntelliJ library
   entries), plus a filesystem **docroot** (FR-8).

A page that names the project's own classes (`<zscript>`, `use="…"`, a custom EL function) needs
one more thing that is *not* required for a plain layout: the module must have been **compiled**,
because FR-7 hands the helper JVM the compiled-output roots, not the sources. Nothing compiles it
for you — a never-built module renders such a page as a COMPOSE failure naming the class (L-3).

| Project type | Works? | Why |
|---|---|---|
| **Maven** | ✅ Yes | IntelliJ's Maven import creates the module and attaches ZK (and transitive deps) as libraries from the local repo → `OrderEnumerator` sees them. `src/main/webapp/WEB-INF` satisfies the docroot rule. |
| **Gradle** | ✅ Yes | Same mechanism — Gradle import populates the module's library classpath identically. |
| **Spring Boot jar** | ✅ Yes | ZULs live on the classpath under `src/main/resources/web/`; the `SPRING_BOOT_CLASSPATH` rule serves them at their production URL and the resource roots on the render classpath make `~./` resolve. |
| **Neither (IntelliJ-native / JPS `.iml`, Ant, Eclipse-imported, plain folder)** | ⚠️ Conditional | Works **only if** IntelliJ knows the module and the ZK jars are attached as **module library dependencies**. If so, it renders exactly as for Maven/Gradle. |
| **No module / no ZK on the IntelliJ classpath** | ❌ No render | e.g. a bare directory opened without a module, or a webapp whose ZK jars sit only in `WEB-INF/lib` but were never attached as IntelliJ libraries → `NO_ZK_JARS`. The docroot walk would still succeed; the blocker is the classpath. |

**The precise trigger is not the build tool** but: "are the ZK jars on the module's resolved runtime
classpath as IntelliJ sees it?" Two corollaries: the **launcher jar is bundled in the plugin**, so
no build tool is needed at runtime; and the **render JVM** is the project SDK, falling back to the
IDE's own JRE, so a project with no configured SDK still previews.

---

## 4. Limitations

IDs are stable — the user guide links to them. "**Shipped**" marks a v1 limitation that was since
resolved and is kept here only so the ID does not get reused.

### 4.1 Fidelity
- **L-1 First paint only.** In the plugin's isolated mode no AU round-trip is driven; `POST /zkau`
  gets an empty answer. Interactions needing a server round-trip (button `onClick` → Java handler,
  paging, sorting, tree expansion) are not simulated. Client-side `w:` handlers *do* run — they
  are browser JavaScript. The launcher's `--isolation off` lifts this for its own callers (FR-34).
- **L-2 No user-class fidelity.** ViewModels / Composers / converters / validators are never
  instantiated (the `UiFactory` hook, FR-16 — not the classpath), so MVVM-bound values render as
  **dimmed placeholders** (the expression text) and `@command` is unwired. Intentional; it will
  not "improve" later. This is the plugin's mode: the standalone launcher can run controllers with
  `--isolation off` (`zk-preview-launcher/README.md`), which the plugin does not use. Unchanged by FR-7 handing over the compiled output: the hook returns a
  no-op composer without ever resolving the class name. `?listeners=json` keeps this: it reads the
  Composer/ViewModel class files as bytes (ASM, relocated into the hooks jar) and never loads them.
- **L-3 zscript.** Left enabled, and since FR-7 hands over the module's compiled output it can
  resolve the project's own classes. A class that is genuinely absent — the module was never
  built, or the build is stale — still produces a structured COMPOSE failure rather than a render.

### 4.2 Environment / platform
- **L-4 JCEF required** for the in-IDE render. Mitigated, not removed: the card diagnoses the
  cause and offers the external-browser fallback (FR-3).
- **L-5 ZK must be on the IntelliJ module classpath.** See §3 — presence on disk is not enough.
- **L-6 Module-scoped.** A `.zul` with no owning module falls back to project-level entries and a
  weaker docroot; resolution quality degrades and may yield `NO_ZK_JARS`. See also R2-MAJ1.
- **L-7 Docroot heuristic.** Non-standard layouts fall back to a content root or the file's
  parent, which may not match how the app is actually served — resources under an unmatched
  docroot may 404.

### 4.3 Behavior / lifecycle
- **L-8 Idle JVMs.** A helper JVM stays alive while at least one open preview pane uses it, and is
  stopped as soon as none does (#144) because its last pane moved to another key or ended its
  newest prepare without a server (no ZK jars, a target that did not resolve, or launchers whose
  files changed during every start). When its last pane closes, or a pane closes while its prepare
  is still getting the server, it is stopped 30 s later (`IDLE_SERVER_GRACE`) unless a pane resolving
  to its key uses it by then: IntelliJ closes and recreates the editor when a tab is dragged to
  another split or window, replaced as the single-click preview tab (often before its launcher is
  up), or evicted by the tab limit, and each such move would otherwise restart the JVM. Another pane's activity does not stop it early; a new key that supersedes it (below) and
  closing the project do. Reopening a tab after the 30 s starts a new JVM.
  The service records which server a pane uses in the same hold of its lock that finds or registers
  that server, so a server is never stopped as unused between being handed to a pane and being
  shown (a new key from another pane can still supersede it, as below); the outcome of an older
  prepare of the pane, or of a prepare that ends after the pane closed, does not count. The server an
  older prepare got is stopped at once if no other pane uses it; the server of a prepare that ends
  after the pane closed lingers for the 30 s as above. A stopped unused launcher's port is announced as below.
  A new key for the same docroot and the same classpath entries (FR-11) also stops the launcher of
  the old key while other panes still show it: a changed configuration file (FR-25), or an entry
  changed on disk -- a build that adds or removes a direct child of an output root (the first
  `metainfo/` folder, a Rebuild that recreates the root) changes the root's own size and mtime, and
  a jar can be replaced in place. The launcher of the old key is stopped when a preview asks for the new one. Its port
  then goes out on `PreviewServerStoppedListener.TOPIC`, and every open pane showing that launcher
  prepares again: a jar replaced in place, or a tab opened after the change, would otherwise leave
  other panes on a page whose server is gone.
  A classpath that gained or lost an entry -- the first build, which creates the output root, or a
  dependency change -- does not stop the old launcher by itself; it stops once no open pane uses it.
  Stopping on the docroot alone would also cover those, but a `.zul` in an excluded folder of the
  docroot resolves the project's classpath, not its module's, so two such panes would stop each
  other's launcher on every build (measured: `getModuleForFile` is null for a file in an excluded
  folder, in a 2023.3 fixture; the docroot then comes from the same `WEB-INF`/`webapp` scan,
  unbounded).
  Nothing prepares a pane again on a change of the project model alone, so after a dependency change
  without a build the open pane keeps using the old launcher, and the launcher keeps running, until
  the next build, a saved configuration file, or the tab is reopened.
- **L-15 Compiled classes are loaded once per helper JVM.** The `ScopedZkClassLoader` lives as long
  as the process, and the classpath `signature()` hashes each *entry's* own size/mtime — editing a
  `.class` in place does not change its parent directory's mtime, so a rebuild usually neither
  reloads the class nor forces a new helper JVM. A preview open across a rebuild keeps rendering
  with the classes as of its first render; closing every tab that uses the launcher for 30 s (L-8), restarting
  the IDE, or changing a dependency, which does move the signature, picks them up; a dependency
  change takes effect once the next build or reopened tab prepares the pane again (L-8).
  Deliberately not fixed by hashing the output tree: a key that
  moved on every build would start a new launcher, with its JVM spawn and ZK bootstrap, after every
  build, the build before each run included. The `metainfo/zk` `zk.xml`, `config.xml` and
  `lang-addon.xml` are the exception (`lang.xml` is not: an edit to it shows only in a new launcher):
  their content is in the server key (FR-11), and a change stops the old launcher (FR-25), so a
  rebuild that changes one also reloads the project's classes. So does a rebuild that moves an
  output root's own size or mtime (L-8).
- **L-9 Refresh on save only.** Unsaved edits don't update the preview (300 ms debounce after the
  VFS write).
- **L-10 Raw error body — *shipped*.** v1 showed the raw HTTP-500 JSON; 1.0.0 renders the
  formatted error page with a stack trace and a GitHub report link (FR-17).
- **L-11 First-run cost.** The first preview for a pair pays JVM spawn + ZK bootstrap latency
  before the port is reported.

- **L-16 Configuration file edits (#81, #120).**
  - A save during a pane's first start is missed: the pane learns which files to watch from its
    first result, so it follows only the next save.
  - After a save, the old launcher is stopped before the new one has reported a port. If the new
    one fails to start, the pane shows the failure and no launcher serves that docroot until the
    next save, build or reopen.
  - The project's own classpath `metainfo/zk/zk.xml` (a Spring Boot project's resources, for one)
    is filtered like `WEB-INF/zk.xml` since #116 (FR-25, FR-26), and its `metainfo/zk/config.xml`
    and `metainfo/zk/lang-addon.xml` since #118, its `metainfo/zk/lang.xml` since #143 (FR-25).
    The same files inside a dependency jar are still applied unfiltered. One that sets
    `org.zkoss.zk.config.path` stops the launcher (FR-25).
  - A build outside the IDE's Build menu (`mvn package` in a terminal) sends no build event, and
    an open pane sees its output only through a VFS event, which an excluded or unloaded output
    root may never produce. The change then shows at the pane's next re-prepare: a save of a followed file, a
    build from the IDE, or closing and reopening the `.zul` file. The key reads the files from
    disk, not from the VFS, so that re-prepare sees the new content. A saved source copy in a
    resource root needs no build (FR-25).
  - Deleting the source copy from a resource root leaves the built copy in the output root, which
    then applies until a build removes it.
  - On ZK older than 8.0.2, `<library-property>` accepts only `<value>`: a kept `<list>` form makes
    ZK skip that property and the project's later settings. The isolation hooks should be unaffected,
    since those versions also read the config path in a separate step; that comes from their
    bytecode, and the launcher has not been run on them.

### 4.4 Known gaps carried from the design record
- **L-12 Addon-only classpaths.** The ZK-jar *presence* gate (`isZkJar`) recognizes core + known
  addon prefixes (`zk-`, `zul-`, `zkbind-`, …, `zkcharts-`, `zkpivot-`, `keikai-`); an addon jar
  outside this list is misjudged as "no ZK". **Three real misses are known**, found while building
  the add-on matrix (§8): Calendar ships as `calendar-3.2.1.jar` and CKEditor as
  `ckez-4.25.0.1-lts.jar`, neither matching any prefix, and the listed `zkpivot-` matches nothing —
  the real Pivottable artifact is `pivottable-3.1.0-Eval.jar`. Consequence is narrow and the fix is
  a one-line list change: `detectZkPresence` reports `NONE` only for a module whose **only** ZK jar
  is one of these, and the handoff classpath is unaffected either way — `filterLibraryJars` passes
  *all* library jars, which is why every affected row in §8 still renders.
- **L-13 Error position.** `line`/`column` are `null` when ZK reports no position and the failing
  element has none recorded (FR-31), e.g. "Unsupported parent for X" on a `<row>` with no
  attributes, or a binding that fails to evaluate with controllers run. A ZK structural limit,
  not a plugin bug.
- **L-14 Cross-version verification.** `runPluginVerifier` runs against IC-2023.3, IU-2025.3 and
  IU-2026.2 (`zkidea/build.gradle`) as a release step. It does not model classloader visibility or
  check that an extension's implementation class exists (FR-3).

---

## 5. Open findings

Two code reviews covered the whole feature (all plugin-side classes + ~35 launcher classes). Their
Criticals and must-fixes are fixed and verified — the classloader lock, silent `/zkau/web/*`
failures, the stuck-loading pane, mock-servlet path traversal, the docroot boundary clip, the
placeholder-dimming merge, off-EDT process start, bounded stderr, session-per-render, the threaded
HTTP server, encoded-length URL cap and the loopback authority check. What follows is what is
**still open**, re-checked against the source in December 2026. IDs are the review's
(`R2-` prefixed from review #2) and appear in commit messages.

### Major
| ID | Finding | Where | Impact |
|---|---|---|---|
| **R2-MAJ1** | `withinBoundary` returns `true` when `boundaryRoots` is empty, so a **module-less** `.zul` re-opens the unbounded ancestor scan the boundary clip was added to prevent. | `DocrootResolver.withinBoundary` | A module-less file under any ancestor named `webapp` gets a far-away docroot → every `<include>`, CSS and image breaks on a layout the developer knows is correct; self-heals once the module imports, so it gets reported as "flaky". Fix: when there is no boundary, skip the scan and go straight to the classpath-web-root check and the parent fallback. |
| **R2-MAJ2** | `getMimeType` always returns `null`. **Unconfirmed** — level is provisional. | `MockServletContextCore` | Benign *if* ZK always sets content types itself (`DHtmlUpdateServlet` does for the paths we drive). If ZK ever falls back to `ServletContext.getMimeType`, assets are served with no `Content-Type` and a strict browser refuses them → a deterministically unstyled preview. **Resolve the question before scheduling a fix.** |
| **R2-MAJ3** | The external-link handler's `userGesture` clause lets non-gesture navigations load in-pane. | `JcefPreviewBrowser.installExternalLinkHandler` | A script-driven `location.href=`, `<meta refresh>` or HTTP redirect (all `userGesture == false`) replaces the render *inside the editor tab* — e.g. an `index.zul` bouncing to corporate SSO. There is no toolbar/back button, so recovery (save again, or reopen the tab) is undiscoverable. Loopback URLs already return `false` regardless of gesture, so the clause has no upside. |

### Minor
| ID | Finding | Where |
|---|---|---|
| **R2-MIN1** | The debounced reload lambda checks `browser != null && previewUrl != null` but not the `disposed` flag (its sibling in `startPreview` does) → Ctrl+S then Ctrl+W can `reload()` a disposed browser, surfacing as a red "IDE Internal Error" badge naming ZKIdea. Cosmetic, but reads as instability. | `ZulPreviewFileEditor.installRefreshListener` |
| **R2-MIN2** | The `.zul` source is inlined in a ```` ``` ```` fence without escaping; a literal triple backtick in the source closes the fence early and swallows the environment block of the GitHub issue. | `PreviewIssueReporter` |
| **R2-MIN3** | The content-root fallback returns the *first* matching boundary root, not the *nearest* (the javadoc says nearest). Bites only with nested content roots, e.g. a Maven aggregator whose child WAR sits inside the parent's root. | `DocrootResolver` |
| **R2-MIN4** | Response-body capture hardcodes UTF-8 and ignores `characterEncoding`. Latent today (nothing in the preview path sets another charset); if it fires, the symptom is 亂碼 for legacy Big5/Shift_JIS apps — a real ZK constituency. | `MockHttpServletResponseCore` |
| **R2-MIN5** | The standalone launcher's inline `--classpath` is split on `File.pathSeparator`, so a jar path containing a literal `:` (legal on Unix) is mis-split. The plugin is not affected: it writes one path per line to a file passed with `--classpath-file` (#75). | `CommandLine` |
| **R2-MIN6** | `resourceFile(null)` throws NPE instead of returning `null` as a container would → an NPE error page instead of a clean 404. | `MockServletContextCore` |
| **R2-MIN7** | The docroot containment guard is purely lexical, so a **symlink** inside the docroot escapes it. Not a vulnerability: the only threat model is previewing an untrusted project, where `<zscript>` already grants code execution in the launcher JVM — reading one file through a symlink is a strict downgrade. Note the *fix* carries the user-facing risk: the preview docroot is the dev source tree, where symlinked asset folders legitimately occur, so a strict `toRealPath()` check must be scoped to the project's **content roots**, not the docroot, or it will 404 real assets. | `MockServletContextCore`, `PreviewHttpServer.readZulSource` |
| **R2-MIN8** | `setDateHeader`/`addDateHeader` are silent no-ops, so `containsHeader`/`getHeader` report the value was never set. Latent — headers are not forwarded today (see M4). | `MockHttpServletResponseCore` |
| **R2-MIN9** | `PreviewHttpServer.stop()` closes the HTTP server and executor but not the `RenderEngine`, and `Main`'s shutdown hook calls only `stop()`. (`RenderEngine.close()` itself destroys both servlets and fires `contextDestroyed` since #142.) Harmless per-process; a leak for the "independently callable / embedded" use the factory advertises. | `PreviewHttpServer`, `Main` |
| **R2-MIN10** | The javax mocks' class javadocs still say "Jakarta" (the dedup `sed` was lowercase-only). Contributor-facing only. | `javax/mock/*.java` (5 files) |
| **M4** (review #1) | `send()` forwards only `Content-Type`; a conditional-GET header (`ETag`/`Last-Modified`) is silently dropped. A redirect's `Location` is no longer dropped: the engine reads it and the server answers with a `302` or a notice card (FR-17a, #68). | `PreviewHttpServer.send` |

### Carried over from field reports

Open items left behind by shipped bug fixes — the defect itself is fixed, these are the
"while we were in there" remainders. No review IDs; they came from user reports, not a review pass.

| Finding | Where | Impact |
|---|---|---|
| **Single-jar installs fail with the JVM's error, not a diagnosis.** `launcherJarNextTo` resolves `zk-preview-launcher.jar` next to the plugin's own jar without checking that it exists. For a single-jar install that is `plugins/zk-preview-launcher.jar`, which is handed to `java -jar`, so the first component that notices is the JVM, several layers down: *"Unable to access jarfile …"*. The plugin held every fact needed to say "you installed the wrong artifact". Fix: check that the resolved launcher jar exists, and throw a message naming the `.zip` — it already surfaces on the error card, since `resolveLauncherJar()` runs inside `startGuarded` and `rootMessage` walks to the root cause. | `ZulPreviewServerService.resolveLauncherJar` | The install mistake is easy to make (see §6) and the resulting message points nowhere near the cause. |
| **`README.md` documents no way to install a locally built plugin** — it covers `runIde`, `publishPlugin` and Marketplace installs only. That gap is what produced the single-jar report above. Fix: a short "install a local build" step naming the `.zip` and warning that `build/libs/*.jar` is a build intermediate. | `README.md` | Documentation. |
| **`@Tag("addons")` is not acted on by Gradle.** The tag is on `AddonRenderMatrixTest`, but no `addonTest` task exists and the default `test` task excludes nothing, so the matrix runs on every build. The render is cheap (bootstrap 240–390 ms, under 1 s per row); the cost is 11 `mvn dependency:build-classpath` invocations — ~15 s warm, minutes cold, with little sharing across five distinct ZK cores. | `zk-preview-launcher/build.gradle` | Default build is minutes slower than it needs to be, and offline/credential-less machines pay resolution timeouts to reach a skip. |
| **`setAttribute(name, null)` stores a null instead of removing the entry**, deviating from the servlet spec. This is the same latent shape as the fixed zkcharts NPE (`MockServletContextCore` rejected a null value and killed the launcher before it bound a port). No add-on in §8 trips it. | `MockHttpSessionCore`, `MockHttpServletRequestCore` | Latent; cheap two-line fix behind a mock-boundary unit test. |
| **Only ZK EE evaluation jars leave a thread after `RenderEngine.close()`**: their licence-quota `Timer` and a shutdown hook. Since #142 a render ends its session and `close()` fires `contextDestroyed`, so other classpaths leave no engine thread (`EngineReleaseTest`, on 9.6.0.2, 10.1.0-jakarta and 11.0.0-Beta). Harmless in production: a startup failure leaves through `System.exit` (#139). | ZK EE evaluation jars | None in the shipped path. |

### Deferred by decision
- **Helper stderr never reaches `idea.log`.** The launcher now logs `/zkau/web/*` failures to
  stderr, but `ManagedPreviewServer` only surfaces its bounded `stderrTail` when the process dies
  *before* reporting a port — so for a healthy server those lines still reach nobody. Forwarding all
  helper stderr needs a decision on level and filtering (ZK bootstraps through `java.util.logging`
  → stderr, which is why the tail is capped in the first place).
- **Lower-value tail from review #1**, unfixed and unscheduled: `RenderResult.failure` has no null check;
  an already-open tab does not detect a mid-session helper-JVM crash (the next save just shows a
  browser error); `VariantDetector`'s fallback reintroduces ordering risk when no canonically-named
  `zk-*.jar` exists.

---

## 6. Deliberate non-goals & won't-fix

- **AU round-trips / interactivity (L-1) and real bound values (L-2)** — permanent for the IDE
  pane; the launcher's opt-in `--isolation off` exists for command-line and agent callers, and
  with it the launcher processes server events too (FR-34). They keep the
  maintenance surface small and the ViewModel/Composer story clean ("your application does not run
  in the IDE"). Placeholder rendering (FR-16) is the intended ceiling.
  Note the story is about *application lifecycle code*, not about bytecode in general: since FR-7
  hands over the compiled output, code the page itself invokes — `<zscript>`, a `use="user.X"`
  component, a custom EL function — does execute in the helper JVM. Since #118 the bootstrap
  classes a project directory's `metainfo/zk/config.xml` or `lang-addon.xml` names (a listener, a
  message loader) do not (FR-25), and since #143 neither do those its `lang.xml`, logback,
  log4j2 or log4j 1.x configuration or `META-INF/services` files name (a renderer, an appender, a service provider); a kept `<component-class>` is still loaded at bootstrap, and on
  ZK 9.6 initialised there, and a kept lang-addon `<zscript>` runs on a page whose own zscript runs
  (§2.9, residual risks). `<zscript>` always could execute arbitrary code (R2-MIN7); what
  changed is which classes it can reach.
- **`ForbiddenLoadTracker` is a no-op in production** — by design. `Main` calls
  `RenderEngineFactory.create` with tracker `null`; the real guarantee is the `UiFactory` no-op hook,
  which, while isolation is on, returns a no-op composer without ever resolving the ViewModel/Composer class name. The
  tracker is a **test-only lock** on that invariant, and the launcher's own AC-4(i) allowlist
  assertion is about the *launcher's* test classpath, not about what the plugin hands over.
  A production blocklist would change the isolation model for no additional guarantee.
- **The render classpath entry is the whole resource root, not just `web/`** — cannot be narrowed.
  ZK's `ClassWebResource` resolves `~./foo.zul` to the classpath resource `/web/foo.zul`, so the
  entry must be the directory that *contains* `web/`. Narrowing it would break `~./` resolution.
  The residual — the root's `metainfo/zk/config.xml`, `lang-addon.xml` and `lang.xml` are scanned.
  Since #118 (and #143 for `lang.xml`) ZK reads only their filtered copies (FR-25), so a configured
  listener, message loader or page renderer no longer runs at the helper JVM's ZK bootstrap; the
  root's logback, log4j2 and log4j 1.x files and `META-INF/services` files are not handed out at all (#143).
- **jakarta/javax duplication is reduced, not eliminated.** The drift-prone *logic* lives once
  (Bridge over `mockcore/*Core` for the mocks, Template Method via `AbstractRenderEngine` for the
  engines; verified 0 semantic divergence). The remaining `@Override` interface shells cannot be
  merged — the two servlet APIs share no supertype — without reflection/proxies or codegen.
  `MockServletOutputStream` is the one mock with no shared core (it `extends` the per-namespace
  abstract class).
- **Single-jar plugin installs will not be supported.** Gradle produces two artifacts and only one
  is an installable plugin:

  | Path | What it is | Launcher? | jsoup? | Instrumented? |
  |---|---|---|---|---|
  | `build/libs/zkidea-<v>.jar` | the plugin's **own classes only** — a build intermediate | no | no | no |
  | `build/distributions/zkidea-<v>.zip` | the **plugin distribution** (`zkidea/lib/*`) | yes | yes | yes |

  The launcher is added by `prepareSandbox`, which feeds the **zip** — not by the plain `jar` task
  (FR-13). *Install Plugin from Disk* copies a handed-in jar into `plugins/` as-is, while a zip is
  unpacked to `plugins/zkidea/lib/…`, so a single-jar install is identifiable on disk and is broken
  by construction: no render helper, no jsoup for `ZKNews`, and the uninstrumented jar rather than
  `instrumented-zkidea-<v>.jar`. The preview is merely the first place it shows.

  Making it work would mean embedding the launcher jar inside the plugin jar and extracting it to a
  temp dir at runtime — and the install would *still* be broken for the other two reasons. A plugin
  with bundled dependencies is distributed as a zip; that is the supported shape. Fail with a clear
  diagnosis instead of half-supporting a shape that cannot work. *(The diagnosis itself is still
  open — see §5, "Carried over from field reports".)*
- **The two report assemblers stay separate** (§2.7). Each side legitimately owns facts the other
  cannot see, and the launcher's OS/JDK are deliberately the render JVM's. They are kept in step by
  the shared label contract, locked by tests on both sides.

---

## 7. Verification assets

- **Both servlet variants** are exercised against real ZK jars (javax/ZK 9.6 and jakarta/ZK 10) —
  `ZulSyntaxCorpusTest` (15 ZUML construct groups), `ImplicitObjectsElTest` (24 of 25 EL implicit
  objects resolve live; `event` is correctly `null`), `RenderFidelityTest`, `IncludeTest`,
  `ApplyTemplateUriTest`, `ClasspathResourceResolutionTest`, `RealWorldSmokeTest`,
  `BrowserEquivalentTest`.
- **Isolation** — `IsolationTest`, `IsolationChildProcessTest` (a real spawned process),
  `ListenerListingTest` (a render and a listing load no fixture class; no static initializer runs),
  `CoreIndependenceTest` (the mock cores import no servlet API),
  `ScopedZkClassLoaderConcurrencyTest`.
- **Add-ons** — `AddonRenderMatrixTest` over `testutil/AddonMatrix` (§8).
- **Freshness & environment** — `EditReloadFreshnessTest` (the reported three-step edit sequence
  over real HTTP on both variants), `PreviewCacheHeaderTest` (page and error page are `no-store`, a
  `/zkau/web/*` asset is not), `LauncherJvmVersionGateTest` (the JDK-17 gate plus the packaged-jar
  bytecode-level drift check), `PreviewContextMenuTest` (menu surgery and command routing).
- **Manual fixtures** — `manual-test/` (WAR; `src/main/webapp/preview/**` including the syntax
  corpus and deliberate error cases) and `manual-test-springboot/` (Spring Boot jar layout).

---

## 8. Add-on support

ZK add-ons are the population most likely to break the preview: they register `WebAppInit`
listeners, ship their own `lang-addon.xml` + WPD/JS/CSS **inside their jars**, and probe for
licenses — three things the mock container fakes. `AddonRenderMatrixTest` renders each row below
against the real launcher and asserts three things: the render succeeds, the add-on's **widget
class** appears in the HTML, and the add-on's own **WPD** serves a non-empty 200 (the "renders
unstyled" failure mode, invisible to a render-only assertion).

### 8.1 Verified matrix

Versions are **reviewed constants**, never queried live, so a passing suite never depends on what
got published this morning. All 11 rows render.

| # | Add-on | Coordinates | Add-on version | ZK core | Variant | Widget marker | WPD pkg |
|---|---|---|---|---|---|---|---|
| 1 | Charts | `org.zkoss.chart:zkcharts` | 12.5.0.0 | 9.6.0.2 | javax | `chart.Charts` | `chart` |
| 2 | Charts | `org.zkoss.chart:zkcharts` | 12.5.0.0 | 10.1.0-jakarta | jakarta | `chart.Charts` | `chart` |
| 3 | Calendar | `org.zkoss.calendar:calendar` | 3.2.1 | 9.6.0.2 | javax | `calendar.CalendarsDefault` | `calendar` |
| 4 | Calendar | `org.zkoss.calendar:calendar` | 3.2.1 | 10.1.0-jakarta | jakarta | `calendar.CalendarsDefault` | `calendar` |
| 5 | Pivottable | `org.zkoss.pivot:pivottable` | 3.1.0-Eval | 10.1.0 | javax | `pivot.Pivottable` | `pivot` |
| 6 | Pivottable | `org.zkoss.pivot:pivottable` | 3.1.0-Eval | 10.1.0-jakarta | jakarta | `pivot.Pivottable` | `pivot` |
| 7 | Keikai | `io.keikai:keikai-ex` | 6.3.0 | 10.3.0.1 | javax | `zssex.Spreadsheet` | `zssex` |
| 8 | Keikai | `io.keikai:keikai-ex` | 6.3.0-jakarta | 10.3.0.1-jakarta | jakarta | `zssex.Spreadsheet` | `zssex` |
| 9 | Keikai | `io.keikai:keikai-ex` | 5.12.0 | 9.6.2 | javax | `zssex.Spreadsheet` | `zssex` |
| 10 | CKEditor | `org.zkoss.zkforge:ckez` | 4.25.0.1-lts | 9.6.0.2 | javax | `ckez.CKeditor` | `ckez` |
| 11 | CKEditor | `org.zkoss.zkforge:ckez` | 4.25.0.1-lts-jakarta | 10.1.0-jakarta | jakarta | `ckez.CKeditor` | `ckez` |

**Mismatched pairings are the point, not an accident.** zkcharts 12.5 is built against ZK 9.6.5 and
renders on ZK 10.1.0-jakarta; pivottable 3.1 is built against ZK 10.0.0 and renders on both 9.6 and
10.1. Even Keikai — a server-side spreadsheet that a one-shot mock render was expected to be
structurally unable to host, needing its own servlet mapping, server push and a license — renders
its full spreadsheet widget tree without any of them.

### 8.2 Facts a maintainer will get wrong from first principles

Each of these was guessed incorrectly before being measured; changing a row without re-checking them
produces a test that passes for the wrong reason.

- **Every row pins its own ZK core**, so `Variants.both()` (hard-wired to ZK 9.6.0.2 / 10.1.0-jakarta)
  cannot be reused — required for Keikai, whose variants carry *different version strings*
  (6.3.0 ↔ 10.3.0.1, `6.3.0-jakarta` ↔ `10.3.0.1-jakarta`), and whose jakarta line only starts at
  5.13.0, making 5.12.0 javax-only. Calendar's pom declares **no ZK dependency at all**, so the
  generated pom must supply the core itself.
- **The Keikai artifact is `keikai-ex`, not `keikai`.** `io.keikai:keikai`'s `lang-addon.xml`
  declares no components; `<spreadsheet>` (widget `zssex.Spreadsheet`) lives in `keikai-ex`, which is
  also what real Keikai projects depend on. Plain `keikai` fails all three rows identically with
  `DefinitionNotFoundException: spreadsheet`.
- **The asset URL is the dotted *widget* package, not the `<javascript-module name>` and not the
  jar's directory layout** — `/zkau/web/<hash>/js/<pkg>.wpd`. `calendar.wpd` is 200 while the module
  name `calendar.calendars.wpd` is 404; `pivot.wpd` is 200 while `pivottable.wpd` is 404. `<hash>` is
  a per-ZK-build segment scraped from the rendered HTML (`/zkau/web/([^/]+)/`). The probe genuinely
  discriminates: against the charts classpath, `chart.wpd` → 200 while `charts.wpd`/`zkcharts.wpd` →
  404.
- **Widget markers must be alphanumeric** — ZK 10 escapes `-` as `\-` in rendered widget values. All
  five current markers already are.
- **`<charts width="600px"/>` throws `NumberFormatException`** — `org.zkoss.chart.Charts.setWidth`
  takes a number, unlike every ZK core component. The fixture omits the unit.
- **Repository ids in the generated pom must match the `<server>` ids in `~/.m2/settings.xml`**
  (`ZK EE`, `Keikai EE`) or the credentialed rows fail to resolve.
- **Eval jars print a license banner to stdout** announcing a 12-hour uptime cap. It does not break
  the port handshake — `ManagedPreviewServer` matches `PREVIEW_PORT=(\d+)` with `find()` per stdout
  chunk — but assertions must target the widget/DOM, never the banner, and Eval artifacts can be
  re-published under the same coordinates.

### 8.3 Coverage boundaries

- **Credentials.** Only the two Calendar rows resolve from the free repo (`mavensync.zkoss.org/maven2`,
  GPL). Charts needs ZK EE, the three Keikai rows need Keikai EE, Pivottable comes from ee-eval — all
  via `~/.m2/settings.xml` credentials that do not exist on CI. Rows are `Assumptions`-gated on
  resolution, so a machine without creds or network **skips and prints why**, never false-fails; CI
  coverage is partial by construction.
- **Reporting.** Gradle's console prints rows as `[1]`…`[11]`, but the row id
  (`keikai-ex-6.3.0-jakarta-zk10.3.0.1-jakarta`, …) is the `<testcase name>` in the XML and HTML
  reports, so a failing row is identifiable.
- **`ForbiddenLoadTracker` is deliberately not asserted here.** It records loads of a
  caller-supplied forbidden prefix; these fixtures reference no user code, so the assertion would be
  vacuously true. Isolation is covered by `RenderFidelityTest` and the `Isolation*` tests instead.

### 8.4 What a broken add-on row means

The one add-on defect ever found was the zkcharts NPE (`MockServletContextCore.setAttribute`
rejecting a null value, killing the launcher before it bound a port) — six of these rows would have
caught it. Should a future version break a row: smallest-boundary failing test first, minimal fix,
row goes green. If a row ever becomes **unfixable**, the deliverable changes shape rather than
disappearing — the preview must *fail well* (a structured `RenderError` naming the add-on and why,
not a dead launcher) plus a limitation recorded in §4.

A reported failure is not automatically a preview defect. `<ckeditor>` was reported as failing to
preview with `DefinitionNotFoundException`; the reporter's `pom.xml` had the `ckez` dependency
commented out, so no jar defining the component was on the module classpath at all. The real defect
was the **diagnosis** — `ErrorMapper` classified it through the generic `isUiException` branch and
echoed ZK's wording, which reads as a broken preview or a typo. It now reports "Unknown component
`<ckeditor>`: no ZK jar on this module's classpath defines it …" at phase `PARSE`, where ZK actually
raises it, locked by `UnknownComponentDiagnosticTest` (same fixture, ZK core alone).
