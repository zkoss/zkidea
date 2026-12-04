# Potential Ideas for ZK IntelliJ Plugin Features

This document contains a list of potential features for the ZK IntelliJ plugin, based on an analysis of user support tickets. The goal is to identify common pain points for ZK developers and propose features that could help alleviate them.

## 1. ZK Project Configuration Inspector

A tool window that analyzes the project's configuration (`pom.xml`, `zk.xml`, `web.xml`) and detects common issues.

### Features:

*   **Dependency Validation:**
    *   Detect missing or incorrect ZK EE/PE Maven repository configurations in `pom.xml`.
    *   Identify when ZK EE/PE components are used in a ZUL file without the corresponding dependencies in `pom.xml`.
    *   Provide quick fixes to automatically add the correct repositories and dependencies.
*   **Security Analysis:**
    *   Scan for insecure default settings (e.g., allowing HTTP GET requests for desktop removal).
    *   Suggest security best practices and provide quick fixes to apply them.
*   **`zk.xml` Validation:**
    *   Detect common misconfigurations in `zk.xml`.
    *   Provide a visual editor for `zk.xml` to simplify configuration.

## 2. Enhanced ZUL File Editor

Improvements to the ZUL file editor to provide more context-aware assistance.

### Features:

*   **Real-time Component Validation:**
    *   Validate ZUL components against the project's classpath in real-time.
    *   If a user tries to use a component that is not available in their project's ZK edition (e.g., an EE component in a CE project), show an error with a clear explanation and suggest a solution.
*   **Security Annotations:**
    *   Display in-editor warnings for potentially insecure component usage.
*   **Code Generation:**
    *   Add a feature to generate boilerplate code. For example, a right-click action in the project view to "Enable ZK EE Support" that would automatically configure `pom.xml` and `zk.xml`.

## 3. ZK Security Assistant

A dedicated tool to help developers secure their ZK applications.

### Features:

*   **Security Checklist:**
    *   Provide a checklist of common security best practices for ZK applications.
*   **Vulnerability Scanner:**
    *   Scan the project for common ZK-related security vulnerabilities.
*   **Automated Configuration:**
    *   Automate the process of applying security configurations, such as disabling GET requests for sensitive operations.

## 4. ZK MVVM Tooling

Tools to improve the development experience with ZK's MVVM pattern.

### Features:

*   **ViewModel and View Navigation:**
    *   Easy navigation between a ZUL file and its associated ViewModel.
*   **Data Binding Validation:**
    *   Validate data bindings in ZUL files against the properties and commands in the ViewModel.
    *   Show errors for bindings to non-existent properties or commands.
*   **Refactoring Support:**
    *   When a property or command in a ViewModel is renamed, automatically update the corresponding data bindings in the ZUL files.

## 5. ZK 11 Follow-ups (not yet filed)

Collected on 2026-12-04 from [New Features of ZK 11.0.0 Beta](https://docs.zkoss.org/small-talk/2026/12/01/new_features_of_zk_11_0_0_beta.html). Already filed and therefore not repeated here: #81 (Layout Preview applies `zk.xml` theme), #89 (Marble utility classes in `sclass`/`class`), #92 (bundled `zul.xsd`/`zk.xsd` for ZK 11), #93 (renamed CSS variables), #94 (`stubonlyDescendants`), #95 (`ctrlKeys`), #96 (schema from the project's ZK jar).

*   **`--zk-*` CSS variable completion:**
    *   Complete Marble's component-level variables in the ZUL `style` attribute (`style="--zk-...: ..."`) and in `var(--zk-...)` inside `.css` files. Complements #89, which covers class names only.
    *   Open question: a machine-readable list of the variables is needed. So far only the tables in the ZK docs (`zk_style_customization_guide/css_variables.md`) are known; check whether `zul.jar` ships one, as it does for utility classes.
*   **Codeeditor content assistance:**
    *   Inject the language named by `<codeeditor language="...">` (`java`, `sql`, `javascript`, ...) into a static `value`, so the IDE highlights and checks the embedded text.
*   **`~./` path navigation:**
    *   ZK 11 lets `<label-location>` in `zk.xml` use the `~./` prefix for label bundles under `/web` in a JAR. Ctrl+Click on `~./...` (in `zk.xml`, and in ZUL `src` attributes) should open the file under `src/main/resources/web/...`.
*   **CSP nonce hint:**
    *   In strict-dynamic mode the generated `script-src` drops `unsafe-inline`, so an inline `<script>` needs `nonce="${cspNonce}"`. When the module's `zk.xml` enables `csp-strict-dynamic-enabled`, warn on a ZUL `<script>` without a nonce and offer a quick fix that adds it.
*   **Edition-aware schema:**
    *   Version awareness is filed as #96 (load `zul.xsd`/`zk.xsd` from the project's own `zul` jar). That jar's schema still includes EE components such as `daterangebox` and `searchbox`, so a CE project is still offered them. Warn when a component is not available for the module's edition (see also section 2, "Real-time Component Validation").

Reviewed and judged to add little IDE value beyond the schema: SBOM, WCAG 2.2 / za11y, Responsive Grid/Listbox behaviour, Carousel/Avatar details, Chosenbox contains-filtering.
