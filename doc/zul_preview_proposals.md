# ZUL Layout Preview — Proposed Launcher Features

> Features specified for `zk-preview-launcher` but **not implemented**. None of the endpoints below
> exists in the launcher yet: it ignores these query parameters and answers with the page's HTML.
> What the launcher does today is in [zul_preview_spec.md](zul_preview_spec.md) §2.5. When a proposal ships, move its
> entry back into that section and describe what was built.
>
> The FR numbers continue [zul_preview_spec.md](zul_preview_spec.md)'s numbering, so a shipped
> proposal keeps its number.

- **FR-29 (render outcome as JSON)** `GET *.zul?error=json` renders the
  page exactly as `GET *.zul` does (same mode, `--controller-timeout` budget and isolated retry) and
  answers with the outcome instead of the markup: the body is `RenderResult.toJson()` unchanged
  (`SUCCESS`, `REDIRECTED`, `NOT_SERVED` with its `httpStatus`, or `FAILURE` with the structured
  error, the same body `?listeners=json` sends for a failed render), with status `200`, `200`, the
  not-served status, and `500` respectively. The redirect target stays off the body, as
  `toJson()` already decides, and travels on the `X-ZK-Preview-Redirect` header as for the page.
  Any other `error=` value is `400`, like an unknown `listeners=` format. The
  `X-ZK-Preview-Controllers` headers are set as on the page. Why: a caller without a browser, or one that only wants to know whether a
  page renders, currently has to parse `ErrorPageRenderer`'s HTML by its CSS classes (zul-writer's
  `preview-zul.py` does), a contract nobody promised. The branch structure is
  `PreviewHttpServer.handleListenerListing`'s.
- **FR-30 (`@Wire` listing)** `GET *.zul?wires=json` renders the page
  as `?listeners=json` does and lists, for every composer that extends ZK's `SelectorComposer` and is
  applied on the page, each `@Wire` field and setter: its name, declared type, the selector, and the
  components it matches (`idPath`, `treePath`, `tag`). The rules mirror ZK's
  `Selectors.wireVariables`:
  - a non-empty `@Wire` value is a selector, matched with ZK's own `Selectors.find` from the applied
    component, as `ComposerListeners` already does for `@Listen` (S4);
  - an empty value wires the fellow whose id is the field name (or the setter's property name);
  - for a single-valued target, ZK injects the **first match that is an instance of the declared
    type** and otherwise injects `null` without any error (`Selectors.injectComponent`). That silent
    `null` is what the listing exists to expose.
  Two warnings: `wireMatchesNothing` (the selector or fellow name matches no component) and
  `wireTypeMismatch` (components match, none is an instance of the declared type, so the field ends
  up `null`). A declared type from ZK or the JDK is loaded to decide; a project type is decided from
  its class files' superclass chain; anything still unknown is reported as `undetermined`, never
  guessed. Composer classes are read as class files, never loaded, as for listeners; this needs
  `ClassFactsReader` to collect field facts (name, descriptor, annotations), which it does not today.
  Out of scope for v1: arrays and collections (reported with their matches, no type warning),
  `Selectors.wireComponents` called from a ViewModel, and `GenericForwardComposer`'s auto-wiring.
  Why: a misspelled or mistyped `@Wire` field fails silently as a later `NullPointerException`. In
  zul-writer's evaluation run R3, an agent found one only by re-reading its composer; neither the
  validator nor a render reports it.
- **FR-32 (component tree)** `GET *.zul?tree=json` renders the page as
  `?listeners=json` does (same mode, budget, isolated retry and failure body) and answers with the
  component tree after the first render. Each node carries `uuid`, `id` (or `null`), `tag`, `file`,
  `line`, `visible`, `sclass`, `zclass`, `mold`, `hflex`, `vflex` (each `null` when the component
  has no such property) and `children`, in ZK's child order. The rules:
  - `file`/`line` are the declaring element's, as in FR-31; components created by `forEach` share
    their element's line; components from an `<include>` carry the included file; components
    created from a `<template>` carry the line of the element inside the template;
  - an element whose `if`/`unless` made ZK skip it is listed under its parent as
    `{"tag":…,"file":…,"line":…,"created":false}`, so a missing component can be told from a
    misspelled one;
  - components created by Java code (a composer, a renderer's default output) have `line: null`;
  - `visible` is the component's own flag; a node is also hidden when an ancestor is, which the
    caller derives from the tree.
  The tree reflects the mode the page was rendered in. In an isolated render no composer or binder
  runs, so bound properties keep their declared defaults and model-driven children are absent; a
  bound `visible` or a model's items show their real state only with controllers run
  (`--isolation off`). Each node's binding annotations are FR-33's job, not repeated here.
  Why: in the debug evaluation C4 and C5 asked which element a rendered `uuid` came from, why an
  element is not shown (C5: a `visible` bound to a `false` field) and whether a list was drawn from
  its template or by ZK's default renderer (C4); C6 and C7 asked for the ZUL line, which FR-31
  covers. The DOM shows only `uuid`s, and `?listeners=json` lists only components with listeners.
- **FR-33 (binding listing)** *The `problems` part of `?bindings=json` has shipped (#159, see
  [zul_preview_spec.md](zul_preview_spec.md) §2.5); what follows is the part still proposed. It
  would extend the same answer, and needs a render, which the shipped part does not.*
  `GET *.zul?bindings=json` renders the
  page as `?listeners=json` does and lists, for every component with MVVM annotations, each binding:
  the component (`uuid`, `id`, `tag`), the attribute or event, the annotation (`init`, `load`,
  `bind`, `save`, `command`, `global-command`, `form`, `template`, …), its expression and its
  `file`/`line` (ZK keeps a location on every annotation, `Annotation.getLocation()`). One warning,
  in both modes:
  - `templateNotFound`: a `model` or `children` binding, no renderer set on the component (e.g.
    `itemRenderer`, `rowRenderer`), no `template` resolver annotation, and no template of the name
    ZK looks up (`model` or `children`, with a `:group`-style subtype where ZK adds one) on the
    component or an ancestor. ZK then draws each item with its default renderer (a listitem
    labelled with the item's `toString()`, a `Label` per child) and reports nothing
    (`BindListitemRenderer`, `BindChildRenderer`). The warning lists the template names that are
    declared there, so a misspelled name stands next to the expected one.
  A declared template that no binding uses is not a warning: ZK's MVC default renderers also read
  the `model` template (`ListboxDataLoader`, `GridDataLoader`), for a model a composer sets, which
  the listing cannot see.
  With controllers run (`--isolation off`), each `init`/`load` binding also carries the `value` it
  evaluated to in the first render, as captured by ZK's own binding debugger
  (`org.zkoss.bind.DebuggerFactory`), so the ViewModel is never called again to read it. Values are
  shortened to a fixed length and marked when cut. Isolated renders have no `value` fields: no
  binder runs there, because the launcher replaces every composer, `BindComposer` included.
  A binding that throws while evaluating fails the whole render, so this endpoint answers the
  failure body without a line: ZK reports such a failure with no position, after every element
  exists, which FR-31 does not cover.
  Why: in the debug evaluation C3 (a misspelled `@load` path), C4 (a misspelled template name) and
  C5 (a `visible` bound to a field that defaults to `false`) each needed a binding's runtime value
  or its template match, which only a hand-written helper or an edited copy of the page could show.
