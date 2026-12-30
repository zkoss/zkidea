# Testing Guide

Who should read this: anyone who writes or verifies launcher (`zk-preview-launcher`) tests, preview
tests, IntelliJ plugin fixture tests (`BasePlatformTestCase`), manual fixtures under `manual-test/`
or `manual-test-springboot/`, or who is diagnosing a preview report. Read the section that matches
the kind of test or check you are about to write, before you write it or claim it works. When you
learn a new test or verification lesson, add it to the matching section.

## 1. Prove the production seam

- **A green test proves nothing about the production seam. Generate the input through the producer's production code path.**
  Whenever component A produces input that component B consumes, write a test that builds that input
  with A's production code before you claim the integration works. The preview launcher tests once
  passed a full `mvn dependency:build-classpath` classpath, while the plugin's own filter produced a
  ZK-only, starved classpath. Every test was green and every preview failed in the real IDE.
- **The test classpath is not the shipped classpath.** The Gradle IntelliJ plugin puts every
  `ideaIC/lib/*.jar` on the test classpath, including `lib/lib-client.jar`, which the running IDE never
  loads and which contains `org.cef.**`. A test that claims "JCEF is unavailable" therefore linked
  against classes production does not have. Before you trust a test that says "dependency X is
  absent", check where X comes from in the test JVM (`getProtectionDomain().getCodeSource()`).

## 2. Launcher render tests: markers

- **HTTP 200 is not "renders correctly."** Check the rendered values in the HTML (for example
  `label:'...'`), not only the status code, and check against the real app (Jetty) as well as the
  preview. The `tree-mvvm` fixture returned 200 from both servers, but its treecells were empty in the browser.
- **A corpus marker must be load-bearing: the token must be produced BY the construct under test.**
  For every "renders" case, ask: if the construct silently did nothing, would this still pass? If yes,
  the marker is decoupled from the construct. Fixes:
  - Put the token inside the construct's output. A `w:onFocus="alert('CLIENTFOCUSMARK')"` body is
    emitted verbatim into the rendered HTML, so the token appears only if the client attribute was processed.
  - Set the visible property through the construct: `<attribute name="label">ATTREVENTLABEL</attribute>`.
  - Use a variant with no silent fallback. A native `n:fieldset` has no ZUL component equivalent, so a
    broken native namespace fails hard on the unknown element instead of rendering an ordinary `Div`.
  - Write a negative proof: `zk:if="false"` must hide its token, so a dropped `zk:` prefix would leak it.
  In one earlier pass, four cases asserted the widget's own `label`/`value`. They proved that the page
  composed, but nothing about the listener, `<attribute>` or native passthrough they were named for.
  A separate review caught all four.
- **Marker text must be hyphen-free.** ZK 10 (jakarta) escapes `-` as `\-` in rendered widget values
  (`value:'CP\-ONLY FRAGMENT CONTENT'`), while ZK 9.6 (javax) does not. Keep markers alphanumeric, or
  normalize `\-` to `-` before matching.
- **Measure a marker on the classpath the test resolves, and keep a control render in the test.**
  Launcher tests run on `Variants`, which resolve EE classpaths (`zk9support` 9.6.6, and `manual-test`'s
  pom on the non-evaluation 10.1.0-jakarta). A marker measured on CE classpaths did not carry over. On EE, an
  `<hbox>` renders `cssflex:false` by itself, so `org.zkoss.zul.css.flex=false` is not visible there.
  `<disable-theme-uri>~./zul/css/zk.wcs</disable-theme-uri>` fails an EE render with an
  `IndexOutOfBoundsException` from zkmax's `TabletThemeURIHandler`; Jetty fails the same page the same way.
  Each case of `ProjectZkXmlTest.allowedCategoryChangesTheRenderedPage` therefore renders a control
  docroot without the setting and asserts the marker's opposite. A marker the setting does not produce
  fails the test instead of passing it.
  - A library property set through `-D` is not a stand-in for one set in `zk.xml`. The `-D` route loaded
    no `ScriptErrorListener` class; the `zk.xml` route did.
  - A probe `metainfo/zk/zk.xml` in a classpath directory is filtered like `WEB-INF/zk.xml` (#116),
    so it can carry only allow-listed settings. To reach ZK unfiltered (a class-valued property, a
    config path), package the probe in a jar, as `ProjectZkXmlTest.withJarredZkXml` does.
  - A test that swaps the thread context loader to offer a bogus JAXP provider must restore it before
    its own XML assertions run: the test's XPath helper looks the provider up too, and then fails
    whether or not the code under test is fixed (`parserProvidersFromTheContextLoaderAreNotUsed`).
  - A probe `metainfo/zk/zk.xml` on the classpath needs `<config-name>` and `<depends>zul</depends>`,
    and the file must come after `zul`; otherwise ZK's theme setup fails with a null `ThemeResolver`.
    A directory probe without a `<config-name>` is now dropped by the launcher instead.
  - A directory probe `metainfo/zk/config.xml` gets the same filter, and a directory
    `metainfo/zk/lang-addon.xml` keeps only its identity, components, client resources, look-only
    library properties and `<zscript>` (#118).
    A probe message loader therefore never loads; package such a probe in a jar to reach ZK unfiltered.
    The isolated render of a canary composer applied by a definition passes whether or not the filter
    works, so pair it with a controllers-on control in which the tracker records the composer
    (`ProjectZkXmlTest.projectLangAddonComponentComposerIsNotLoaded`). On the red run the message loader's
    `ClassNotFoundException` aborts the whole add-on, so the page fails on the unknown component too;
    assert the tracker in the same `assertAll` so the failure names the canary class.
  - A directory probe `metainfo/zk/lang.xml` gets ZK's stock renderer and template classes and
    loses its other classes, and a directory logback, log4j2 or log4j 1.x file or `META-INF/services` file is hidden (#143). On the red
    run a class a project `lang.xml` or services file names aborts ZK's bootstrap, so the engine
    throws before any assertion; render through `assertDoesNotThrow` with a message that lists the
    tracker's attempts (`ProjectZkXmlTest.renderReportingAskedClasses`). A logback probe needs a
    logback classpath (`ZkClasspathResolver.resolveLogback()`); the jakarta variant resolves log4j2.
    The jakarta variant has log4j2 2.19.0. The javax variant has log4j 1.x only when it resolves
    from the local `zk9support` project, so the log4j 1.x probes use `resolveLog4j1()` instead. Give each hidden
    log4j file its own case with that file as the only project file, or the first rule to work
    turns every case green. A log4j2 `packages=` attribute cannot carry a canary: log4j2 scans
    only `.class` files that exist, so it never asks for a canary name. Name the canary through a
    class-valued attribute instead (a JDBC appender's `<ConnectionFactory class=...>`), or in a
    `Log4j2Plugins.dat`, where log4j2 loads every listed class.
    ZK takes a native element's template from the page's language (`Parser.parseItem`), so a probe
    for a project language's native template starts with `<?page language="..."?>`; a `.zul` page
    that reaches the language through `xmlns:p` stays in `xul/html` and passes whether or not the
    template is kept. Text takes the label template of its parent component's language instead.
- **Failure paths need the canary tracker.** A test that expects a render failure must pass
  `new ForbiddenLoadTracker(List.of("org.zkoss.zkpreview.testcanary."))`, as `StructuredFailureTest`
  does. With a null tracker, the canary class loads from the parent classloader and
  `zscript-missing-class.zul` renders a green 200 page instead of the error page. See `RenderErrorPageHttpTest`.
- **To prove a class is never loaded, keep it off the test JVM's classpath.** The `testcanary`
  classes sit on the test classpath, so in-process tests reach them through the scoped loader's
  parent and need a `ForbiddenLoadTracker` to tell. The `?listeners=json` fixtures instead live in
  their own `listenerFixtures` sourceSet and reach a render only through its classpath (as a
  project's `target/classes` would), so the tracker's empty list and the static-initializer probe
  measure the code under test. Pair the empty list with a control in which the same tracker does
  record loads (controllers on), and let a probe signal through a system property, since its
  class lives in another classloader.
- **Pin the ZK release when the claim names one.** `Variants.both()` takes whatever 9.x
  `zk9support` resolves (9.6.6 EE here), not 9.6.0.2. A test that must cover exact releases uses
  `ZkClasspathResolver.resolveManualTest(version)` (`Variants.pinnedReleases()`), which overrides
  `zk.version` in `manual-test/pom.xml`.
- **Build in-process engines on non-evaluation ZK EE jars.** The evaluation jars (`-Eval`) start a
  licence-quota `Timer` and a shutdown hook per engine that nothing stops, so every closed engine keeps
  its class loader. With `manual-test`'s 10.1.0-jakarta-Eval as the jakarta variant, a mid-run heap
  dump held 129 such loaders, and a late full GC on the default 512m heap still left 432m live (#142). `ZkClasspathResolver.resolveJakarta()`
  therefore overrides `zk.version` to the non-evaluation build, which needs the ZK EE repository's
  credentials. Keep an evaluation build only where the claim is about it, in a child process
  (`CommandLineProcessTest`, #139).
- **"Rendered HTML unchanged" needs a measured noise floor.** Two renders of the same page with the
  same jar differ in the desktop id (`dt:'…'`) and the four-character component-uuid prefix. Diff
  baseline against baseline first, normalize exactly what differs there, then diff baseline against
  the change; anything left is real.
- **Use a real-world corpus as the gate, not only hand-written fixtures.** Rendering every ZUL under
  `manual-test`, and cross-checking with `validate-zul.py`, caught a case (an annotation-shaped
  `templateURI` treated as a literal path) that no hand-written fixture anticipated. When you define an
  acceptance gate, ask which corpora are available.
- **Hypothesize, run, then lock.** Write each corpus case with a hypothesized `Outcome` and marker, run it,
  and lock only what is observed. A defect (for example a crash where Jetty renders) becomes a filed gap,
  not a relaxed assertion. Discovery cases can still match their hypothesis on the first run, so keep the
  discipline anyway. A data-driven shape that worked: one `@ParameterizedTest` over a `List<SyntaxCase>`
  (group, fixture, outcome, present, absent, phase), crossed with `Variants.both()` through a cartesian
  `@MethodSource` (48 cases × 2 variants in one method). A Playwright live-DOM sample
  (`SyntaxCorpusBrowserSampleTest`) checked four representative fixtures more deeply.

- **Do not detect a ZK behaviour by scraping its bootstrap script.** The client `redirect` command a
  first-paint `Executions.sendRedirect` writes is escaped differently by version:
  `['redirect','["\\/",""]']` on ZK 9.6, `['redirect','[\x22\\\/\x22,\x22\x22]']` on ZK 10 and 11,
  which also wrap it in `zk.afterLoad(...)`. A page's own text may contain the word as well. Read ZK's
  own state from a hook instead (#68 reads the aborting reason in an `ExecutionCleanup`), and keep a
  control fixture whose text mentions the word.
- **A zscript redirect still renders the component tree; only an Initiator aborts before compose.**
  Measured on ZK 9.6, 10 EE and 11: `<zscript>Executions.sendRedirect(...)</zscript>` still serializes
  the page's components next to the `redirect` command, while `<?init?>` leaves the tree empty
  (`{},[]`). A rule such as "an empty tree means a redirect" therefore misses the zscript case; give
  each trigger its own fixture.

- **Check a presence marker in every local version, not on a sample.** "ZK 11 jars contain
  `web/zul/css/utility-classes.json`" was checked on four hand-picked jars. Review found that FL builds
  before a certain date, and all jakarta FL builds, lack the file. Scan every local version (including FL,
  jakarta and Eval builds) before you rely on a file in a versioned jar as a marker. Reading the version
  value itself (the `lang.xml` `<version-uid>`) was simpler and matched `Version` in every jar; list it as
  an alternative in the plan.

- **Clear every hook `ThreadLocal` in the render's `finally`, not only before the next render.** A
  per-render `ThreadLocal` in a hooks class (loaded by the engine's ZK class loader) that is merely
  reset at the start of a render stays on the pooled thread afterwards, and its value keeps the closed
  engine's class loader reachable. In #155 the new tests passed alone; the full suite then failed
  `EngineReleaseTest` and ran out of heap in an unrelated test. Run the full launcher suite before
  trusting a new hook, and pair any `ThreadLocal` with a `remove()` in `renderOnce`'s `finally`, as
  `IsolationScope.clear` and `CreationTrace.reset` are.

- **A probe that compares ZK versions must name its output by a value read at run time.**
  `org.zkoss.zk.Version.UID` is a compile-time constant, so a probe compiled against 9.6.0.2 prints
  `9.6.0.2` on every runtime, and 10.1.0 and 10.1.0-jakarta share the same UID anyway. In the #159
  feasibility run, per-version files overwrote each other and a behaviour of one classpath (an
  expression built on first evaluation, not at parse) was first reported as true of every version.
  Read the UID by reflection, write one output directory per runtime, and record which servlet
  flavour ran (the mock request's class name).
- **Name the jar set, not only the ZK version, when a probe finds a difference.** The same #159
  behaviour was then put down to ZK 11.0.0-Beta; it came from ZK EE's `BindEvaluatorXImplEx`, which
  zkmax 9.6.0.2 and 10.1.0 carry too, and only the 11.0.0-Beta classpath (from `manual-test-zk11`)
  had zkmax. Before attributing a result to a version, diff the classpaths' artifact lists.
- **A classpath without zkbind must also drop zkmax and zkex.** On ZK 10.1.0 and 11.0.0-Beta their
  config registers zkbind classes, so the launcher fails to start (`NoClassDefFoundError:
  org/zkoss/bind/Validator`); a CE MVC project carries neither (`BindingCheckTest`).

- **Order a test classpath like the plugin: ZK jars first, project directories last.** A launcher test
  that put the project directory first hid #143's regression: a project copy of zul's `lang.xml`
  replaces the stock language only when it loads later, and then it lost `msgzul` (`plus` in
  `ProjectZkXmlTest` appends the project directory, as `ZulPreviewServerService.launcherClasspath` does).

- **Check a DOM attribute in a browser, on every kind of component.** The served HTML shows only that
  the server sent an attribute to a widget. A treeitem's widget has no element, so an attribute set on
  it disappears, and a zhtml tag ignores `setClientAttribute` altogether. `PlaceholderMarkerTest` reads
  the live DOM, and skips only when no browser launches: `SyntaxCorpusBrowserSampleTest`'s catch-all
  turns any browser-side exception into a skip.

## 3. Plugin fixture tests

- **The persisted VFS can keep new fixture files invisible.** `.sandbox/system-test` keeps the VFS between
  runs. New files added to an existing fixture directory (`v-new`) were not seen, while a brand-new
  directory (`v-fl-early`) was. A recursive `VfsUtil.markDirtyAndRefresh` on the fixture root fixed the
  light tests but not a heavy test run alone, because a recursive refresh only visits directories already
  loaded in this JVM. Fixture code that reads directories under `src/test/testData` must refresh them after
  loading every child (`ZkSchemaLibraries.allowAccess` does this). When a test fails only on fixture files
  you just added to an existing directory, suspect the VFS before the code.
- **Adding a child to a classpath directory changes that directory's own size and mtime.**
  `ZkClasspathFilter.signature` hashes each launcher-classpath entry's path, size and mtime, so a
  server-key test that creates `classes/metainfo/zk/zk.xml` in an empty `classes` directory changes the
  key through the signature, and passes for the wrong reason before any fingerprint code exists (#120).
  Create the folders first, then take the "before" key, then write the file
  (`PreviewServerKeyTest.createConfigDirectory`).
- **To prove a file is not read under a lock, hand the code a recording `File`.** Where an API takes
  `List<File>`, pass a `File` subclass whose `length()`, `lastModified()` and `isDirectory()` record
  `Thread.holdsLock(lock)`; no threads or timing are needed
  (`SupersededServerTest.noClasspathEntryIsReadUnderTheServiceLock`, #120).
- **A same-length rewrite within one second is invisible to the VFS.** A fixture test that rewrote `lang.xml`
  with a same-length version string saw no change event, so the cached value was never dropped. Change the
  file length or force a refresh in the test. Also, do not cache a result that failed because of I/O (for
  example a jar still downloading), and key a cached value by the path it actually reads.
- **A plain-JUnit test that spawns and destroys a real process needs an initialized IntelliJ `Application`.**
  `KillableProcessHandler.destroyProcess()` calls `ProgressManager.getInstance()`, which needs
  `ApplicationManager.getApplication()`. `Application` is a global singleton that the first
  platform-touching test in a run bootstraps. `ManagedPreviewServerTeardownTest` is green in the full
  `:test` suite and NPEs at `server.destroy()` when run alone with `--tests`. Before you call it a
  regression, re-run it inside the full suite. Prefer a unit gate that needs no `Application`: for example,
  `startGuarded` with a throwing supplier, which yields a failed server whose `portFuture` completes exceptionally.
  The CLI sandbox is not the cause; it permits child-process spawning.
- **"Fix all" on a plain-text PSI shifts offsets.** IntelliJ IDEA Community treats `.css` as plain text, so the
  whole file is one PSI element and every problem anchors to it. A fix that makes the text longer moves the
  ranges of the fixes applied after it. Re-locate each target when it is applied. For a quick fix that changes
  the text length, test "fix all" with several problems on one line.
- **A lookup opened after the prefix is typed does not test typing into an open lookup.** In #65, a change that
  turned typing `base.x` into an auto-popup lookup into `xml:base=""` passed all 35 fixture tests, which
  called `completeBasic()` on an already typed name. A `CharFilter` decides per typed character, against a PSI
  that may still lag behind the text. Open the lookup first (for example on a space), then `type()` the name
  one character at a time, and assert the text after each separator (`.`, `=`).
- **Test picking an item by typing a character, not only with Enter.** An insert handler that adds `=""` or
  `()` must call `context.setAddCompletionChar(false)` when the completion char is the one it inserts, as
  `XmlAttributeInsertHandler` does; otherwise typing `=` gives `=""=` (#65). Add a `type("=")` case next to the
  Enter case. Parentheses differ: a ZUL attribute value does not type over `)`, so inserting `()` for a typed `(`
  still leaves a stray `)` once the user types `)`. Let the typed `(` through instead, and test `type("()")` as
  well as `type("(")` (#129).
- **The light fixture's mock JDK does not resolve `java.lang.String`.** `LightJavaCodeInsightFixtureTestCase`
  runs on `MockSDK[java 1.7]`, whose `String` class does not resolve in this build. A `static final String`
  field is then not a compile-time constant, so `computeConstantValue()` and
  `AnnotationUtil.getStringAttributeValue` return null for a constant reference such as `@Command(Names.SAVE)`,
  while string literals still evaluate. Add a `package java.lang; public final class String { }` stub with
  `myFixture.addClass` before you test constant evaluation (`CommandAnnotationNamesTest`).

## 4. Running Gradle

- **Parallel Gradle runs in one tree corrupt each other's test reports.** `cleanTest` in one run deletes the
  binary test-report store that another run is still writing. The victim build then fails with
  `Could not write XML test results` for up to 28 suites, with zero failing assertions, and it looks like
  "the change broke the regression gate". Measured: the same tree was 3/3 green when run sequentially, and two
  concurrent runs reproduced the failure on the first attempt (`xmlWriteErrors=28`, `assertionFails=0`).
  Run Gradle sequentially, or copy the tree for each Gradle run (`rsync --exclude build`). Do not record this
  signature as a gap.
- **Never run `./gradlew --stop` while other worktrees are active.** All zkidea worktrees share one Gradle
  user home, so `--stop` ends every session's daemons, including another session's `runIde` and its
  verification runs. Stop only the processes you started. When a run dies without a test failure, check
  whether another session stopped the daemons, and rerun before you call it a failure.
- **Read a file, not console output, when you debug a render.** `testLogging.showStandardStreams` interleaves
  and drops lines, so a trace from one fixture can appear under another. Write each render's HTML or trace to
  a scratch file and read that file. A throwaway probe that renders several fixtures through separate engines
  in one JVM can show artifacts too. The authoritative check is the real test harness (`ZulSyntaxCorpusTest`).

## 5. Manual fixtures

- **`--` is illegal inside an XML comment, and the build never parses the `manual-test/**` fixtures.**
  A `--classpath` inside `<!-- -->` in two `manual-test` fixtures threw
  `SAXParseException: The string "--" is not permitted within comments` at XML parse time during `runIde`,
  before ZK reached path resolution. The green launcher and plugin suites did not catch it, because they do not
  parse those fixtures.
  - Never put `--`, or an option such as `--classpath`, inside an XML comment. Reword it.
  - After you author or edit any `.zul` fixture, run `xmllint --noout <file>` on it. Nothing else validates it.
  - Also run this check from the repo root (copied verbatim, with the list indent removed):

    ```bash
    python3 - <<'PY'
    import pathlib, re
    for f in pathlib.Path(".").rglob("*.zul"):
        for m in re.finditer(r"<!--(.*?)-->", f.read_text(), re.S):
            if "--" in m.group(1):
                print("ILLEGAL '--' in comment:", f)
    PY
    ```

  - A fixture is not verified until it has been rendered, not merely written, and it reads as valid.
- **A ZK EE sample pom needs all three ZK repositories.** Copy the known-good repository and dependency block
  from `manual-test/` verbatim, and do not paraphrase a subset: ZK CE, ZK EE-eval, and the ZK EE repository
  `https://maven.zkoss.org/repo/zk/ee`. With only the first two, Maven resolved `zkmax` but silently failed its
  transitive `zkex`. The launcher started, then `zkmax`'s `WebAppInit.init` failed with
  `NoClassDefFoundError: org.zkoss.zkex.ui.comet.CometServerPush$AsyncInfo` and
  "Failed to bootstrap the ZK mock webapp" (exit 1). The failure happens at runtime, not at resolution, so a
  pure path-logic test such as `DocrootResolverTest` cannot catch it.
  - A `NoClassDefFoundError` for a `zkex` or `zkmax` class at `WebAppInit` means a missing or partial ZK EE jar
    on the classpath, not a plugin bug.
  - After you ship a sample that a manual step depends on, verify it end to end: run `mvn dependency:tree` for
    completeness, then drive the real launcher jar against the sample and `curl` the page.

## 6. Diagnosing a preview report

- **Read the live process, read-only, before you theorize.** `ps aux | grep zk-preview-launcher` gives the helper
  and its arguments. `lsof -nP -p <pid> -a -iTCP -sTCP:LISTEN` gives its port. `curl` on that port, compared with
  the `.zul` on disk, shows whether the server is fresh. The plugin jar under
  `~/Library/Application Support/JetBrains/<IDE>/plugins/zkidea/lib/` shows whether the fix is installed: check
  the class's constant pool with `unzip -p … | strings`, not just the mtime. `idea.log` rules exceptions in or out.
  Verify any "is the fix present?" probe against a known-good artifact first, because a loop once reported a
  false "FIX MISSING" for a jar that did contain the fix.
- **Enumerate every cache on the path before you declare a stale-data cause.** For "preview does not update after
  an edit", two independent caches produced the same symptom: ZK's `ResourceCache` (5-second check period on the
  server) and JCEF's Chromium HTTP cache on the client. Each alone reproduces the sequence, so a fix at one layer
  can pass a real end-to-end test while the user still sees the bug. List every cache (server parse cache, HTTP
  cache, browser cache, IDE VFS) and clear or disprove each one. A green test at one layer exonerates only that layer.
- **Read the JCEF cache instead of predicting it.** Do not rule out browser caching by reasoning about Chromium's
  freshness rules. Run `grep -ra "localhost:<port>" ~/Library/Caches/JetBrains/<IDE>/jcef_cache` to find the entry,
  and read `Cache/Cache_Data` (for example with `strings`) to see the stored body and headers.
- **Keep a code deduction separate from a runIde observation.** A conclusion from reading code is not an observation.
  Label each one honestly, and call an error "confirmed" only after you have read that error in the runIde output.
- **Run the mechanism before you implement the "obvious" fix.** A reviewer said `PlaceholderInjector.dim()` skipped
  dimming when a style was already present. Appending to the style looked correct but produced no dim. Instrumenting
  `dim()` showed the style was set in `afterComponentAttached`, yet the serialized page never carried it: ZK
  overwrites a style set at attach time when it assigns the component's static `style` attribute, and otherwise drops
  it before first-paint serialization. The fix applies the dim in a post-composition sweep from
  `PreviewComposer.doAfterCompose`. Prove a fix by rendering, not by re-reading the diff.
