# zk-preview-launcher

A standalone ZUL rendering core. It boots ZK's real `DHtmlLayoutServlet` over a mock servlet
environment in an isolated classloader and serves the rendered first paint over plain HTTP.
Zero IntelliJ dependencies — it is an ordinary `java -jar` program.

It renders **your** ZK jars: none are bundled, and the ZK version, edition and add-ons all come
from whatever you pass to `--classpath`.

Background reading: [../doc/zul-preview-feature.md](../doc/zul-preview-feature.md) (end-user
behaviour) and [../doc/zul_preview_spec.md](../doc/zul_preview_spec.md) (the engineering contract,
including the full limitation list L-1…L-15).

## Who consumes it

| Consumer | How it gets the jar |
|---|---|
| The ZK IntelliJ plugin (this repo) | Bundled at `<plugin>/lib/zk-preview-launcher.jar`, spawned by `ZulPreviewServerService` |
| The `zul-writer` agent skill ([zkoss-demo/agent-skill](https://github.com/zkoss-demo/agent-skill)) | Downloads a pinned version from this repo's GitHub Releases |

Both use the **same artifact**; the release asset is a versioned copy of the jar the plugin ships.

## Requirements

- **Java 17 or newer.** The jar is compiled to class file version 61. An older JVM dies with
  `UnsupportedClassVersionError` at main-class load — *before* printing a port — which is by far
  the most common integration failure. Check the JVM version before blaming the launcher.
- ZK jars for the page you want to render, supplied via `--classpath`.

## CLI contract

```
java -jar zk-preview-launcher-<version>.jar \
     --classpath <File.pathSeparator-separated ZK jars and resource dirs> \
     --webapp <docroot dir> \
     --port <n> \
     [--isolation on|off] [--controller-timeout <seconds>]
```

`java -jar zk-preview-launcher-<version>.jar --help` (or `-h`) prints the short form of this
section, generated from the same flag table the launcher parses with, and exits `0` without
starting a server. The table below adds the detail.

| Flag | Required | Meaning |
|---|---|---|
| `--classpath` | yes, or `--classpath-file` | Jars (and resource-root directories) forming the ZK runtime. Separated by the platform path separator: `:` on Unix, `;` on Windows. |
| `--classpath-file` | yes, or `--classpath` | A UTF-8 file with one classpath entry per line, so paths with spaces or backslashes need no quoting. Wins when both are given. Exists because a large classpath overflows the Windows 32767-character command-line limit. |
| `--webapp` | yes | The document root. Requested `.zul` paths are resolved against it. |
| `--port` | no | TCP port, `0` (default) for an ephemeral one. Always bound to `127.0.0.1`. |
| `--isolation` | no | `on` (default) keeps the isolation hooks in place: no Composer, no ViewModel, dimmed placeholders. `off` runs the previewed project's real controllers — it **executes arbitrary project code** from `--classpath`, so it is opt-in and never used by the IntelliJ plugin. Also settable process-wide as `-Dzkpreview.isolation=false`, but the two are not equivalent: the property is the raw hooks-level switch the isolation canary tests rely on, so it runs the controllers with **no** `--controller-timeout` budget and **no** fail-soft isolated retry, and reports them as `executed` even when the render died inside one. `--isolation off` is the supported route that adds both. |
| `--controller-timeout` | no | Wall-clock budget for a render with `--isolation off`, in seconds (default `10`). On expiry the render is retried isolated. It bounds the **whole** render, not controller time alone — the two are inseparable inside one `service` call. Ignored when isolation is on, so an isolated render can never newly time out. |
| `--parent-pid` | no | Exit when the process with this id exits. The IntelliJ plugin passes its own pid, so the helper JVM does not outlive an IDE that was stopped without closing the project. |
| `--report-plugin`, `--report-ide`, `--report-build`, `--report-layout`, `--report-zkjars` | no | Cosmetic. They populate an environment block on the generated error page. Omit them all and the block is simply left out — the supported standalone case. |

**stdout handshake.** Once the server is bound, and only then, the process prints exactly:

```
PREVIEW_PORT=<n>
```

then blocks until killed. Wait for that line before issuing a request; parse the port from it
rather than assuming the one you asked for (`--port 0` picks its own). It responds to `SIGTERM`
via a shutdown hook. Apart from the `--help` text the launcher writes nothing else to stdout, but a
logger on `--classpath` may (ZK EE's evaluation notice does), so match the line instead of reading
the first one.

**Arguments are checked strictly.** An unknown flag (`--isolaton`), an argument that is not a flag,
a flag with no value after it, a value of the wrong form (`--port abc`, `--port 70000`,
`--controller-timeout 0`, `--parent-pid self`, `--isolation maybe`) and a missing `--webapp` or
classpath are all refused before anything starts. A repeated flag keeps its last value, and a
value may be empty or start with a dash.

**Exit codes:**

| Code | When | Output |
|---|---|---|
| `0` | `--help` / `-h` | the usage text on stdout |
| `2` | a usage error, as above | the usage text, then a last line `error: <reason>`, on stderr; nothing on stdout |
| `1` | any other startup failure, such as no ZK core jar, an unreadable `--classpath-file` or a `--port` already in use | a stack trace, then a last line `error: <reason>`, on stderr, where the reason is the failure's class and the first line of its message |

No error case prints `PREVIEW_PORT=`. The reason is the **last** stderr line so that a caller
keeping only the tail of stderr, as the IntelliJ plugin does, still sees it.

**Endpoints:**

| Request | Response |
|---|---|
| `GET /<path>.zul` | `200 text/html` — the rendered first paint. On failure, `500 text/html` carrying a formatted error page (phase, message, `file:line`, collapsible stack trace). |
| `GET /<path>.zul?listeners=json` | `200 application/json` — the page's event listeners, from the same render (same mode, budget and retry); see [Listener listing](#listener-listing-listenersjson). On failure, `500 application/json` with the structured error `{"status":"FAILURE","error":{…}}`; a missing page is the same `404 text/plain` as above. Any other `listeners=` value is `400`. |
| `GET /<path>.zul?bindings=json` | `200 application/json` — the page's binding problems, read from its page definition without a render; see [Binding check](#binding-check-bindingsjson). A page ZK cannot parse is `500 application/json` with the structured error; a missing page is the same `404 text/plain` as above. Any other `bindings=` value is `400`. |
| `GET /zkau/web/*` | ZK's own JS/CSS, extendlet-processed. |
| `POST /zkau` | A server event (a click, a change) of a page rendered with `--isolation off`: ZK processes it and the Composer's `@Listen` or the ViewModel's `@Command` runs, so the page updates as it would on a server. See [Server events](#server-events-isolation-off). Any other page gets an empty answer, `{"rid":0,"rs":[]}`, and nothing happens. |
| `GET /<any other path>` | The regular file at that path under `--webapp`. Otherwise `404 text/plain` with a fixed body listing the endpoints above. The body is the same for a missing file, a directory and a path refused for leaving the docroot, and it never repeats the request or names the docroot. A browser's document navigation (`Sec-Fetch-Dest: document`) gets an HTML card naming the path instead. |

**Where a failure is.** The error's `file` and `line` come from the exception message when it names
a position (a parse error, a zscript). Otherwise, when the render failed while ZK was creating an
element, they name that element: for example the second element of a duplicate `id`, or an
`<include>` whose `src` does not exist. A failure inside an included page names the included file.
The line is where the element's start tag **ends**, which is where ZK's parser records it. `line` is
`null` rather than a guess when the element has neither a binding annotation nor an ordinary
attribute (only `if`, `forEach`, `apply` and the like, or none), when the failure came after every
element exists (for example a ViewModel getter that throws), or when the element's page is not under
`--webapp` (a page from a jar).

**Deliberately not supported**, so please don't build on it: stdin.

## Choosing `--webapp`

The docroot matters twice: the requested URL path is the `.zul` **relativized against it**, and the
server refuses to serve anything resolving outside it. A `../`-style path cannot work.

The IntelliJ plugin picks it with these rules (`DocrootResolver`), in order — reproduce whichever
fits your project, or just pass the `.zul`'s own directory for a self-contained file:

1. **WAR layout** — the nearest ancestor of the `.zul` that contains `WEB-INF/` or is named `webapp`.
2. **Spring Boot classpath layout** — a directory named `web` sitting directly under a resource root
   (`src/main/resources/web`).
3. The nearest content root.
4. The `.zul` file's own parent directory.

## Assembling `--classpath`

Three entry kinds, in this order — the order is part of the contract:

1. **Every jar on the project's runtime classpath, not just the ZK-named ones.** Narrowing to
   `zk-*` was a shipped crash: `WebManager.<clinit>` needs `org.slf4j.LoggerFactory`. Jars go
   first so ZK's own bundled `web/` resources win any name collision.
2. **The compiled-output roots** (`target/classes`, `build/classes/java/main`, …) of the previewed
   module and the modules it depends on, so a page's own `<zscript>`, `use="…"` or custom EL
   function can resolve the project's classes. Take these from a *production-only* enumeration —
   `target/test-classes` must not reach the render. Isolation from ViewModels and Composers comes
   from the launcher's `UiFactory` hook, which never resolves their class name while isolation
   is on, **not** from keeping these roots off the classpath.
3. **Resource roots** such as `src/main/resources`, which is what makes ZK's `~./`
   `ClassWebResource` pages resolve. Last, mirroring a real container where `WEB-INF/classes` *is*
   the compiled output with the resources already copied into it.

The plugin's own assembly of exactly this is `ZulPreviewServerService.launcherClasspath`.

A quick way to produce one for a Maven project:

```bash
mvn -f pom.xml dependency:build-classpath -Dmdep.outputFile=/tmp/cp.txt -q
java -jar zk-preview-launcher-1.0.2.jar \
     --classpath "$(cat /tmp/cp.txt)" --webapp src/main/webapp --port 0
```

## Servlet variants

javax vs jakarta is auto-detected by byte-scanning `DHtmlLayoutServlet.class` in the supplied jars
(`VariantDetector`), preferring the canonical `zk-<version>.jar`. If no ZK core jar is present the
process fails loudly on startup and never prints a port — check the stderr tail.

## What renders, and what does not

The launcher produces the **first paint, with no ViewModel and no Composer** — their classes are
never even loaded (`?listeners=json` reads them as class files). That means bound
values appear as dimmed placeholder text, model-bound `<grid>`/`<listbox>`/`<tree>` show placeholder
rows, and nothing needing a server round-trip (clicks, paging, sorting) happens.

That describes the default, `--isolation on`. With `--isolation off` the project's own
Composers/ViewModels are constructed and run, the real `Binder` resolves real values, and the
placeholder injector stands down completely — so bound values, model-bound rows and anything an
`apply=` composer fills are the real thing, and a field left blank is a real gap. That mode is
fail-soft: if the controllers throw, cannot be loaded, or overrun `--controller-timeout`, the page
is rendered again with isolation on and served normally, so a broken controller degrades the preview
instead of destroying it. Every `.zul` response says which happened, on the
`X-ZK-Preview-Controllers` header (`skipped` | `executed` | `failed`), with the cause on
`X-ZK-Preview-Controller-Failure` when it failed. The cause is one line: the exception and its
message, then the first frame of the project's own code with its file and line, e.g.
`java.lang.NullPointerException: ... (at com.acme.OrderComposer.doAfterCompose(OrderComposer.java:20))`.
The isolated retry discards the rest of the stack; to see all of it, start the launcher with
`-Dzkpreview.isolation=false` instead, which has no retry, so a failing controller answers the 500
error page with its stack trace.

### Recognizing a placeholder (`data-zkpreview-placeholder`)

Since the release after 2.1.0, every placeholder carries a DOM attribute, so a tool that reads the
rendered page can tell placeholder text from the page's own. It appears only in an isolated render:
the default, and the isolated retry after a controller failed (`X-ZK-Preview-Controllers: skipped`
or `failed`). A render whose controllers ran (`executed`) has none. It changes nothing visible.

The value is one `<property>=<binding expression>` line per placeholder of that component. Several
lines are separated by a newline, in no particular order; split a line at its first `=`.

```html
<span class="z-label" data-zkpreview-placeholder="value=vm.greeting" …>vm.greeting</span>
<span class="z-combobox" data-zkpreview-placeholder="value=vm.choice" …><input value="vm.choice" …></span>
<td class="z-listcell" data-zkpreview-placeholder="label=vm.item"><div …>vm.item</div></td>
<div class="z-grid" data-zkpreview-placeholder="model=vm.rows" …>
```

- The attribute is on the component's **root element**, which may be an ancestor of the element
  holding the text (the `<input>` of a combobox, the content `<div>` of a cell). For
  `<listitem label>` and `<treeitem label>` it is on the cell that shows the label.
- `model=` on a data component means its rows are synthetic. A bound cell in a template row carries
  its own marker; a cell that prints the row itself (`${each}`, or no template) shows
  `<expression>[<n>]` and is covered only by the data component's marker.
- The property need not be visible text (`sclass=vm.style`), and a marked container also holds
  static text (a window with `title=`, a grid with `model=`). To decide whether some text is a
  placeholder, take the element's closest marked ancestor or itself, and check that the text
  contains one of the marker's expressions.
- A bound `src` is never a placeholder (below), so it is never marked.

One binding is not placeholdered: a bound `src` (`<include>`, `<image>`, …) is a URI ZK *loads*
rather than shows, so a constant literal is included for real and anything else leaves `src` unset —
an included section can therefore be missing entirely rather than dimmed.

The project's own bytecode *does* execute where the page itself names it — `<zscript>`, custom
components, EL functions, anything in `metainfo/zk/config.xml` — provided you put the compiled-output
roots on `--classpath`. Client-side `w:` handlers also run.

The full list is L-1…L-15 in [../doc/zul_preview_spec.md](../doc/zul_preview_spec.md) §4 — read it
before reporting a rendering difference as a bug. L-15 is the one that bites a long-lived caller:
classes are read once per helper JVM, so a rebuild is invisible until the process restarts.

## Server events (`--isolation off`)

With `--isolation off`, a page whose controllers ran keeps its ZK desktop, so the browser's
`POST /zkau` reaches ZK and the page behaves as on a server: a click or a change runs the
Composer's `@Listen` or the ViewModel's `@Command`, and the page is updated with ZK's own response.
Such a page carries the response header `X-ZK-Preview-AU: live`. Without it the page's server
events get an empty answer and change nothing: an isolated render (`--isolation on`, the default
and the IntelliJ plugin's mode), and a page whose controllers failed and was rendered isolated
instead.

- **Waiting for an event to finish.** Wait for the `POST /zkau` response that the action causes,
  then for `!zAu.processing()`. Waiting only for `!zAu.processing()` after the action is not
  enough: the client sends the request slightly later, so the wait ends before the event is sent.
  Measured with Playwright on a `@Command` button, 20 clicks each way: waiting only for
  `!zAu.processing()` read the old value 20 times out of 20; waiting for the response first read
  it 0 times. An action with no server-side listener sends no request, so do not wait for one there.
- **Limits.** The 8 most recent live pages are kept; the session of an older one is ended, and its
  events then get the empty answer. Events of one page are processed one at a time. A handler has no
  time budget: `--controller-timeout` covers the render only. Server push and file upload are not
  supported.

## Listener listing (`?listeners=json`)

Answers "what runs when this component fires an event?" for an agent that has no IDE. The
launcher renders the page as usual and reads the listeners off the rendered component tree, so
templates, includes and `if`/`forEach` are already expanded — but only the branch this render
took is visible. Composer and ViewModel classes are **read as class files (with a relocated ASM),
never loaded**, so the isolation promise above holds while listing: no static initializer runs,
and a method signature naming a class missing from `--classpath` costs nothing. Only ZK's and the
JDK's own classes are loaded, to learn which ZK base class a composer extends.

```json
{"schemaVersion":1,"controllers":"skipped","page":"/order.zul",
 "components":[
  {"tag":"button","id":"save","idPath":"/orderWin/save","treePath":"/window[0]/hlayout[0]/button[1]",
   "listeners":[
    {"event":"onClick","source":"listen","detail":"#save",
     "handler":"com.acme.OrderComposer#doSave","handlerLine":17}]}],
 "undetermined":[{"on":"/legacyWin","reason":"addEventListenerCall","detail":"com.acme.LegacyComposer#doAfterCompose"}],
 "warnings":[{"kind":"listenSelectorMatchesNothing","detail":"#sav","subject":"com.acme.OrderComposer#submit"}]}
```

Top level: `schemaVersion` (`1`), `controllers` (the same token as the `X-ZK-Preview-Controllers` header: `skipped` =
isolated render, `executed` = the project's controllers ran, `failed` = they failed and this
listing comes from the isolated retry), `page`, then `components`, `undetermined`, `warnings`.

Only components with at least one listener are listed, in document order. Optional fields are
omitted rather than `null`.

| Component field | Meaning |
|---|---|
| `tag` | ZUL tag name |
| `id`, `idPath` | `id` only when the component has an id. `idPath` is ZK's `Path.getPath` (`/orderWin/save`), and only when every ID space owner above the component has an id too; inside a `<window>` without one, use `treePath` |
| `treePath` | always: tag and **0-based index among all component children** per level, from the page root (`button[1]` is the second child, not the second button). `<zk>`, `<attribute>`, `<template>` and other non-components are not counted. |
| `line` | the ZUL line the start tag **ends** on; present only when ZK recorded one, i.e. on a component that also carries a binding annotation |

| `source` | Declared by | Other row fields |
|---|---|---|
| `zscript` | `onClick="…"` or `<attribute name="onClick">` (S1) | `detail` script text, `line` where it starts (the start tag's last line, or the `<attribute>` element's) |
| `command`, `global-command` | `@command('x')`, `@global-command('x')` (S2) | `detail` command name; `handler` from the nearest `viewModel`'s `@Command`/`@GlobalCommand` |
| `forward` | `forward="onClick=win.onOK"` (S3) | `target` as `<idPath or treePath>.<event>`; or `detail` with the unresolved target text |
| `listen` | a `SelectorComposer`'s `@Listen` (S4), matched with ZK's own selector engine on the real tree | `detail` selector, `handler` |
| `forwardComposer` | a `GenericForwardComposer`'s `onClick$id` (S5) | `handler` |
| `composerMethod` | a `GenericComposer`'s plain `onX` method, on the `apply` component (S6b) | `handler` |
| `code` | a listener object added in code (S7), including a composer adding itself to another component — visible only when the code ran (`--isolation off`) | `detail` the class that declared it (a lambda's enclosing class) |
| `client` | `w:onClick` (S8) | `detail` script text |

`handler` is `<declaring class>#<method>` (a superclass's method names the superclass) and
`handlerLine` the first line of that method's code from the class file, when compiled with line
numbers. A row without `handler` means none was found (e.g. the ViewModel has no method for that
command); `undetermined` says why when the launcher could not look:

| `reason` | Meaning |
|---|---|
| `addEventListenerCall` | isolated render: this composer method calls `addEventListener`; what it adds is unknown |
| `classNotFound`, `classUnreadable` | no class file for a composer, ViewModel or superclass on `--classpath`; or one this ASM cannot parse (e.g. a newer class-file version) |
| `nonLiteralViewModel`, `nonLiteralCommand` | `@init(expr)` / `@command(expr)`: only a run evaluates it |
| `selectorUnparsable` | a `@Listen` value ZK's parser rejects |
| `zkInternalsUnreadable` | page-wide (no `on`): a ZK field or method a source needs is missing in this ZK version, so that source is left out. Forwards are read through ZK's public `getForwards()` getters where they exist (ZK 10 and later) and through private fields only where they do not |
| `collectorFailed` | page-wide: the listing is incomplete |

`warnings` are the two of the IntelliJ plugin's issue #97: `listenSelectorMatchesNothing` (`detail`
the selector, `subject` the handler) and `forwardTargetNotFound` (`detail` the target, `subject`
the component declaring the forward).

Known limitations:

- **One render, one branch.** `if`/`unless`, `forEach`, templates and includes show what this render
  produced. Under isolation a model-bound `<grid>`/`<listbox>` renders three placeholder rows, so a
  listener inside its template is listed three times, on the placeholder components.
- **A page that navigates away during its first paint is still listed.** The listing describes the
  tree the render built, so it does not say that the page redirects (`GET /<path>.zul` does), and a
  redirect from an `<?init?>` leaves nothing to list.
- **An `apply="${…}"` that evaluates to null leaves no trace**: ZK never asks for a composer, so the
  listing cannot tell there was one.
- `onClick="…"` and `<attribute name="onClick">` become the same ZK object; only `line` differs.
- A forward's original text is not kept; `target` is rebuilt from the resolved component.
- No line for most start tags (ZK records one only next to a binding annotation), and never the
  line the tag starts on.
- `onX$id` methods: ZK's `page.getXelVariable` fallback is not tried, and a custom separator
  (`GenericForwardComposer(char)`) is not detected.
- `@global-command` handlers are looked up in the nearest ViewModel only.
- `code` rows name a class, not a method; under isolation a composer's `addEventListener` calls
  are only `undetermined`.

## Binding check (`?bindings=json`)

`GET /<path>.zul?bindings=json` reports the MVVM binding annotations that ZK would reject, or that
its binder would silently ignore. ZK's own parser reads the page into its page definition, so
annotations inside a `<template>` or a shadow element, or on an element an `if`/`unless` skips, are
checked too, although no first paint creates them. Nothing is rendered: no Composer or ViewModel runs
in either isolation mode, and `controllers` is always `skipped`. The parser still loads the classes
processing instructions name (`<?variable-resolver?>`, `<?xel-method?>`), so a missing one fails the
check, as it fails a render.

```json
{"schemaVersion":1,"controllers":"skipped","mvvm":true,"problems":[
  {"kind":"expressionSyntax","file":"/order.zul","line":114,"tag":"decimalbox","attribute":"onChange",
   "annotation":"command","argument":"value","expression":"\\'amountChanged\\'","inTemplate":true,
   "message":"Failed to parse the expression [${\\'amountChanged\\'}]"}]}
```

| `kind` | Reported when | What ZK does with it |
|---|---|---|
| `expressionSyntax` | An argument (`value` or a named one) of `@init`, `@load`, `@bind`, `@save`, `@ref`, `@command`, `@global-command`, `@converter`, `@validator` or `@template` that ZEL cannot build: a syntax error, or a function no declared taglib provides. | Throws once the element is created, or, with ZK EE's evaluator, once the binding is first evaluated. |
| `missingValue` | `@init`, `@load`, `@bind`, `@save`, `@ref`, `@command` or `@global-command` without a `value`. ZK's annotation parser produces one from an `=` inside the expression (`@load(a += 'x')`), which it reads as a named argument. | Throws `loadExpr is null` (or the like) once the element is created. |
| `misplacedAnnotation` | `@command`/`@global-command` on an attribute that is not an event (`selectedItem`, `value`), or `@init`/`@load`/`@bind`/`@save`/`@ref` on an event (`onClick`). An event is `on` followed by an upper-case letter, as the binder tests it. | Ignores it: the command never runs and nothing is reported. |
| `multipleValues` | A binding annotation that holds two values for `value`: an unnamed argument beside a named one called `value`, as in `@command('save', value=item)`. ZK's annotation parser files both under `value`; `expression` lists them. Several unnamed arguments without `value=` are not reported: the parser keeps only the last one, so nothing of the others reaches the page definition. | Throws `only allow one string of @command` once the element is created. |

- `file` is the requested page, `line` the line ZK's parser recorded for the annotation (the start
  tag's closing `>`), or `null`. `argument` and `expression` are `null` for `missingValue`, and
  `message` is ZEL's own for `expressionSyntax`. `inTemplate` is `true` inside a `<template>` and
  inside a shadow element (`<forEach>`, `<if>`, ...), whose content ZK also keeps as a template;
  shadow elements' own annotations (`<forEach items="@load(...)">`) are checked too.
- An expression is compiled with ZK CE's binder evaluator and the page's taglib and
  `<?xel-method?>` functions, and never evaluated: no function it names is called. ZK EE's
  evaluator (`zkmax`) would defer parsing to the first evaluation; both use the same parser.
- `mvvm` is `false`, with no problems, when the page carries none of these annotations.
- Not checked: pages an `<include>` brings in (request them on their own), whether a `vm.` property
  or a command exists on the ViewModel, and errors that only evaluation with real data shows.
- Without zkbind on the classpath, ZK's parser cannot read any page with an annotation (it reads a
  binder setting only zkbind configures), so such a page answers the structured error, as its render
  fails too.

## Building

```bash
./gradlew :zk-preview-launcher:jar             # build/libs/zk-preview-launcher.jar (what the plugin bundles)
./gradlew :zk-preview-launcher:test            # spawns mvn subprocesses and Playwright browsers
./gradlew :zk-preview-launcher:releaseLauncher # build/release/zk-preview-launcher-<version>.jar + .sha256
```

The `jar` task's output name is fixed (`zk-preview-launcher.jar`) because the plugin looks it up by
name; release assets are versioned *copies* under `build/release/`.

The tests resolve real ZK classpaths with `mvn`. Their jakarta variant is `manual-test/pom.xml` on the
non-evaluation ZK EE `10.1.0-jakarta`, so it needs credentials for the ZK EE repository
(`https://maven.zkoss.org/repo/zk/ee`, server id `ZK EE`) in `~/.m2/settings.xml`; without them those
tests skip. The evaluation build is avoided because it keeps every closed engine's class loader
reachable: on it, a late full GC on Gradle's default 512m test heap still left 432m live (#142).

## Releasing

The launcher's assets are attached to the `v<version>` GitHub Release, where `<version>` is
`version` in `zk-preview-launcher/build.gradle`. Usually that is also the IntelliJ plugin's version
(`zkidea/build.gradle`) and the Release is the plugin's own. The launcher can also be released alone,
ahead of the plugin, under its own tag (2.1.0 was); the plugin's next release then takes a later
number, because that tag is used. External consumers pin an exact version and build the download URL
out of the tag name, so the tag and the launcher's `version` cannot drift — the workflow refuses to
publish if they do.

What the number still means:

- **major** — a breaking change to the CLI or the stdout handshake
- **minor** — new flags, or newly supported ZK/servlet combinations
- **patch** — render fixes

Tag `v<version>` (matching `version` in `zk-preview-launcher/build.gradle`) and push. The
[release-launcher workflow](../.github/workflows/release-launcher.yml) builds and publishes both
assets using the repository's own token, uploading into the tag's Release if one already exists.

```bash
./gradlew clean :zk-preview-launcher:releaseLauncher   # verify locally first
git tag -a v1.0.2 -m "zk-preview-launcher 1.0.2"
git push origin v1.0.2
```

The jar is built reproducibly (`preserveFileTimestamps = false`, `reproducibleFileOrder = true`) —
but only for a **fixed JDK build**: Zulu 17 and Temurin 21 produce different digests from identical
sources, because this module sets `sourceCompatibility` rather than `--release` and pins no Gradle
toolchain. So a consumer's pin must be taken from the `.sha256` sidecar of the asset that was
actually uploaded, never from an independent rebuild. Consequently the bytes uploaded must be the
bytes that were digested: publish the jar and the sidecar from the same `build/release/` directory,
and never re-digest after a rebuild.

**Manual fallback**, if Actions is unavailable. Note the failure mode that stalled earlier releases:
`gh` may be authenticated as an account without push rights on `zkoss/zkidea`, and its error message
misleadingly blames a missing `workflow` scope. Verify the account first — `git push` succeeds
regardless, because the remote is SSH and bypasses the `gh` token entirely.

```bash
gh auth switch --hostname github.com --user <org-account>
gh api repos/zkoss/zkidea --jq .permissions          # expect "push": true
cd zk-preview-launcher/build/release
gh release create v1.0.2 --repo zkoss/zkidea \
  --title "zk-preview-launcher 1.0.2" --notes "..." \
  zk-preview-launcher-1.0.2.jar zk-preview-launcher-1.0.2.jar.sha256
# ...or, if the plugin already cut a Release for that tag:
gh release upload v1.0.2 --repo zkoss/zkidea --clobber \
  zk-preview-launcher-1.0.2.jar zk-preview-launcher-1.0.2.jar.sha256
```

## Verifying a downloaded jar

```bash
shasum -a 256 -c zk-preview-launcher-<version>.jar.sha256
```

## License

Apache-2.0, per the repository [LICENSE](../LICENSE). The runnable jar embeds the
`jakarta.servlet-api` and `javax.servlet-api` classes (both Apache-2.0 / EPL-2.0+GPL-2.0-CPE), and
its nested `zkpreview-hooks.jar` embeds [ASM](https://asm.ow2.io/) 9.9.1 (BSD-3-Clause), relocated
to `org.zkoss.zkpreview.hooks.asm`.
