# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

ZKIdea is an IntelliJ IDEA plugin for the ZK Framework, providing enhanced development experience for ZUL files and ZK applications. The plugin extends IntelliJ's XML support to provide ZUL-specific features like code completion, syntax checking, and MVVM annotation support.

## Build System & Commands

This project uses Gradle with the IntelliJ Plugin development plugin.

### Repository Layout

- `zkidea/` - The IntelliJ plugin (Gradle subproject `:zkidea`; its name is the plugin's install folder name, so keep it)
- `zk-preview-launcher/` - Standalone ZUL rendering core bundled into the plugin (Gradle subproject `:zk-preview-launcher`)
- `manual-test/`, `manual-test-springboot/` - Standalone Maven apps used as fixtures for manual and seam tests (not part of the Gradle build)
- `manual-test-zk11/` - Minimal ZK 11 (`11.0.0-Beta`) Maven app for manually checking ZK 11 editor features (not part of the Gradle build)
- `manual-test-zkxml/` - Minimal ZK 10 Maven app whose `WEB-INF/zk.xml` sets a preferred theme, `theme-uri` and `embed`, for manually checking that the Layout Preview applies them (#81; not part of the Gradle build)
- `manual-test-zk11-zkxml/` - Minimal ZK 11 Maven app whose `WEB-INF/zk.xml` links a `theme-uri` stylesheet that recolours Marble; the demo project for Marketplace screenshot 11 (not part of the Gradle build)
- The root only aggregates (`settings.gradle`); run the commands below from it. A task name without a project prefix runs in every subproject that has it (`./gradlew test` runs both suites).

### Common Commands

- `./gradlew build` - Build the plugin
- `./gradlew test` - Run tests
- `./gradlew runIde` - Launch IntelliJ with the plugin installed for testing
- `./gradlew buildPlugin` - Build distributable plugin ZIP
- `./gradlew publishPlugin` - Publish to JetBrains marketplace
- `./gradlew verifyPlugin` - Validate plugin structure and compatibility

### Development Setup

- Java 17 compatibility (source and target)
- Run Gradle on JDK 17. If the machine's default JDK is older, select 17 for the command (e.g. `withjdk.sh 17 ./gradlew test`)
- While a sandbox IDE from `runIde` is open, add `-x buildSearchableOptions` to builds that would otherwise run it (`build`, `buildPlugin`)
- IntelliJ Platform version 2023.3
- Supports IntelliJ versions 233.2 to 251.*
- Dependencies: Maven plugin, Java plugin, JSoup library

## Architecture

### Core Components

**Language Support (`lang` package)**
- `ZulLanguage` - Defines ZUL as XML-based language
- `ZulFileType` - File type registration for .zul files
- `ZulSchemaProvider` - Provides XSD schema for validation
- `ZulIconProvider` - Custom icons for ZUL files

**Code Completion (`completion` package)**
- `MVVMAnnotationCompletionProvider` - Auto-completion for ZK MVVM annotations (@init, @load, @bind, @save, @command, etc.)

**DOM Support (`dom` package)**
- `ZulDomElementDescriptorProvider` - XML element descriptors for ZUL elements
- `ZulDomElementDescriptorHolder` - Project-level service holding element descriptors
- `ZulDomUtil` - Utilities for ZK file detection and ViewModel analysis

**Editor Actions (`editorActions` package)**
- `ZulTypedHandler` - Custom typing behavior in ZUL files
- `WebBrowserUrlProvider` - Browser URL generation for ZUL files
- `MavenRunnerPatcher` - Maven integration patches

**Maven Integration (`maven` package)**
- `ZKMavenArchetypesProvider` - ZK Maven archetypes for project creation

**Project Management (`project` package)**
- `ZKProjectsManager` - Post-startup activity for project initialization
- `ZKPathManager` - Path management utilities

**News System (`newsNotification` package)**
- `ZKNews` - Fetches and displays ZK framework news notifications

### Plugin Configuration

The plugin is configured via `plugin.xml` which defines:
- Extension points for XML completion, DOM providers, file types
- Dependencies on Maven and Java plugins  
- Post-startup activities for project management and news
- Supported IntelliJ platform versions

### Testing

Tests use JUnit 5 with Mockito for mocking. The test structure mirrors the main source structure. Key test patterns:
- Mock IntelliJ platform components (Project, Application, etc.)
- Use reflection to test private methods when needed
- Test network operations with mocked connections

### Key Files

- `zkidea/src/main/resources/org/zkoss/zkidea/lang/resources/zul.xsd` - ZUL schema definition
- `zkidea/src/main/resources/org/zkoss/zkidea/lang/resources/archetype-catalog.xml` - Maven archetypes catalog
- `zkidea/src/main/resources/META-INF/plugin.xml` - Plugin configuration

## Required Reading

Before working on any feature, bug fix, or investigation, **always read [feature_overview.md](doc/feature_overview.md) and [data_binding_navigation_completion.md](doc/data_binding_navigation_completion.md) first**. They map every feature to its implementation classes and explain how each subsystem works. This is essential context for understanding the codebase.

Also read [doc/testing-guide.md](doc/testing-guide.md) before writing or verifying preview, launcher, fixture or plugin editor tests. It records the test and verification rules this repo has learned (e.g. a green headless suite does not prove the IDE integration works). Record a new test or verification lesson in the matching section there; design reasons go into the spec of the feature they belong to.

`tasks/` holds local working notes only (plans, checklists, screenshots) and is git-ignored; put anything a teammate needs to read under `doc/`.

## Development Notes

- ZUL files are treated as XML with custom extensions
- The plugin heavily integrates with IntelliJ's XML infrastructure
- MVVM annotations are a key differentiator from standard XML editing
- Maven archetype support enables quick ZK project creation
- Plugin supports news notifications fetched from ZK website
## 工作守則

- Non-feature changes (docs, `.gitignore`, build housekeeping, notes) may be committed directly to `master`. Features and bug fixes go through a branch and a pull request.
- Write every document meant for a person to read (issue and Jira drafts, reports, plans) inside the working directory: `doc/` for anything shared, `tasks/` for local-only notes. Never leave such a document only in the session scratchpad. Why: the scratchpad is outside the repo and gets cleared, so the user cannot find or keep what was written there.
- Every feature or fix that changes editor behavior (completion, navigation, highlighting, inspections) ships with an IntelliJ fixture test (`BasePlatformTestCase` + `myFixture`, e.g. `ListboxChildCompletionTest`) that drives the real behavior; a Mockito-only test does not count. The ZUL preview (JCEF) stays a manual `runIde` check by the user. Why: green headless tests have passed while the feature was broken in the real IDE (`doc/testing-guide.md` §1), and fixture tests let an agent prove editor behavior without the user.
- When `plugin.xml` registers a platform class as an extension `implementation`, prove the class exists in every IDE that `runPluginVerifier` targets by inspecting that IDE's jars (`unzip -l` / `javap`); a fixture test covers only the 2023.3 SDK. Why: in #76, adding `JetBrainsMarketplaceErrorReportSubmitter` left the verifier reports byte-identical to master, so the verifier does not resolve such classes.
- Manual `runIde` check steps for the user go into a file under `tasks/` the moment they are first given. Use macOS keys (Ctrl+Space opens Spotlight; prefer Cmd shortcuts or menu paths), run every command the user is told to run against the live process first and state its exact expected output, confirm the visible change each step expects actually shows (render it or curl it), spell out any build or reopen step an edit needs before it can be observed, and end with a step that restores any fixture file the user edits. Why: hand-checks for #57, #81, #89 and #94 stalled on a Spotlight shortcut, a `pgrep` that never matched, chat-only steps, and test edits that later blocked a rebase; in #116 a theme stylesheet hid the expected marker and an edited classpath `zk.xml` needed a build first.
- Before handing over a manual `runIde` check, put the fixture files in place yourself, remove leftovers from earlier checks, and `open` the manual-test file, so the user only acts in the IDE and observes. Make every command block the user runs work on its own (no shell function defined in another block), and restore fixtures with per-file `rm -f` or `git checkout --`, never `rm -rf` (denied in auto mode). Why: in #65, #118 and #143 the user had to ask for the file to be opened and the fixtures to be created, a leftover `zk.xml` from #120 changed #118's expected colours, and a step using `lpid` failed in a fresh terminal.
- Before changing completion, navigation or preview behavior, check what ZK itself does: read the runtime source in the local ZK checkout (`local-env`), curl a real render, and search ZK Jira for known issues; do not take an existing feature spec as proof. Why: the #56 spec mixed `@command` and `@global-command`, which ZK resolves through separate providers (#132), and in #97 the `$onClick` render marker and ZK-6102 were supplied by the user.
- After the user's manual `runIde` pass, any later commit that changes the behavior they checked (review fixes, rebase integration) gets the affected manual steps re-offered before the push; a note in the PR body does not replace them. Why: in #4 and #65 such commits went out with only a PR-body note.
- `runIde` launches IntelliJ IDEA Community at the minimum supported version (2023.3), not the user's IDE; confirm a menu entry or action exists there before naming it in manual steps. Why: in #76 the steps pointed to the IDE Scripting Console, which that sandbox does not have.
- Treat an `up-to-date` Gradle test task as not run: use `cleanTest test` (or `--rerun-tasks`) and read the failed and skipped counts from `build/test-results`. Why: in #89a and #94 a cached run reported counts for tests that had not executed.
- Every release follows `doc/release-procedure.md` step by step, and a release plan copies its checklist instead of writing its own steps: it bumps `version` in both `zkidea/build.gradle` and `zk-preview-launcher/build.gradle`, publishes the launcher with `doc/release-launcher-procedure.md` after `publishPlugin`, and is not done until the `Release zk-preview-launcher` run for the pushed `v*` tag succeeded. Why: in 2.0.0 only the plugin version was bumped, so the workflow refused tag `v2.0.0` and the standalone launcher jar was never published, unnoticed until Hawk asked.
