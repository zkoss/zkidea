# Data Binding Navigation and Completion Overview

This document provides a technical overview of the ZK MVVM data binding features in the ZKIdea plugin, including navigation and code completion. It maps high-level features to their implementation classes and BDD test specifications.

---

## Feature overview

### Navigation Features

**MVVM Property Navigation**: Enables developers to jump directly from property references in ZUL binding expressions (like `@load(vm.name)`) to their corresponding Java getter methods in the ViewModel. This feature resolves dotted paths (e.g., `vm.user.name`) by recursively resolving return types of each segment, ensuring that navigation lands on the correct method even in deep object hierarchies. It supports all standard MVVM annotations including `@load`, `@save`, `@bind`, and `@init`.

**ViewModel ID Navigation**: Provides navigation from the ViewModel identifier at the start of a binding chain directly to the ViewModel's Java class. This allows quick access to the ViewModel implementation from any binding point in the ZUL file. The plugin handles multiple ViewModel declarations in nested components, always resolving to the nearest ancestor's defined ID.

**ViewModel Hint Comment**: When a component creates its ViewModel from a runtime expression, such as `viewModel="@id('vm') @init(arg.viewModel)"`, the plugin cannot know the class. A comment `<!-- @init('com.example.FooVM') -->` as the component's first non-whitespace child names the class for the IDE only (ZK ignores it at runtime), so ViewModel ID navigation, property-chain navigation, property completion and `@command` navigation and completion work through that class. A resolvable `@init('...')` literal in the `viewModel` attribute wins; a literal naming a missing class falls back to the hint. The comment must be exactly the `@init('...')` call (single or double quotes), so commented-out markup is never taken as a hint, and a hint on a tag without a `viewModel` attribute is ignored. The hint must be the first non-whitespace child on purpose: one fixed place keeps the rule unambiguous (no choice between two hints, no guessing whether a comment belongs to the previous or the next sibling), and relaxing the position later stays backward compatible, while tightening it would break existing pages. The class name inside the hint is itself a Java class reference: Ctrl+Click opens the class, renaming the class rewrites the hint, and a misspelled class name is highlighted as an error (`ViewModelHintAnnotator`, since the XML highlighter does not check references inside comments).

**Command Binding Navigation**: Facilitates navigation from `@command` arguments to the server-side methods annotated with `@Command`, and from `@global-command` arguments to the methods annotated with `@GlobalCommand`. The two never mix, as in ZK's `BinderImpl`, which looks a command up under its own annotation only: `@command('refresh')` has no target when `refresh` is only a `@GlobalCommand`. A method annotated with both is reached from both, each under its own annotation's name. The `before=`/`after=` commands of `@save`/`@load` name `@Command` methods, since ZK runs them in the phases of a `@command` only. The kind is the `CommandKind` enum, which `ZkBindingReferenceProvider` passes to `ZkCommandReference`, `UnquotedCommandNameReference` and `ViewModelPropertyReference`. An unresolved `@command` name is highlighted as an error, while a `@global-command` reference is soft: another ViewModel, on this page or another, may handle a global command, so a name the current ViewModel lacks is not an error. Only a quoted name navigates. An unquoted name, such as `refresh` in `@command(refresh)` or `@global-command(refresh)`, is an EL variable whose value names the command only at run time, so Ctrl+Click on it opens nothing, even when a method of that name exists, and an unknown one is not an error (`UnquotedCommandNameReference` is soft and never resolves; it only serves completion). The same holds for unquoted `before=`/`after=` values, which get no reference at all. A ViewModel property that holds the name, such as `vm.name` in `@command(vm.name)`, still opens its getter. It intelligently handles cases where the command name in the ZUL differs from the method name due to explicit annotation values (e.g., `@Command("myCommand")`), ensuring developers land on the actual implementation regardless of naming aliases. Because ZK declares the annotation value as `String[]`, every name an annotation lists (e.g. `@Command({"save", "store"})`, or a constant such as `@Command(Names.SAVE)`) navigates to the same method; an annotation that lists no non-blank name uses the method name.

**Template URI Navigation**: Allows navigation to static ZUL template file paths referenced within `@load` or `@init` expressions, such as `templateURI="@load('/WEB-INF/template.zul')"`. It resolves web-context absolute paths by identifying the project's web root (searching for `WEB-INF/web.xml`), enabling seamless transitions between ZUL files in multi-template layouts.

**ZUL Tag Navigation**: Intercepts the default IntelliJ "Go to Declaration" behavior on ZUL element tag names. Instead of navigating to the XSD schema definition (which is rarely useful for ZUL development), it redirects navigation to the matching counterpart tag—clicking an opening `<window>` jumps to the closing `</window>` and vice versa. For self-closing tags, it navigates to the tag itself, effectively acting as a no-op that prevents unwanted jumps to the schema.

### Completion Features

**ViewModel Property Completion**: Provides smart code completion for properties and methods within data binding expressions based on the current ViewModel's type. It suggests getter-backed properties (filtering out "get"/"is" prefixes), other public methods (Enter inserts "()", or reuses parentheses already after the name, with the caret inside when the method takes parameters; a typed "(" goes in as typed, since a ZUL attribute value neither pairs "(" nor types over ")"), and correctly propagates types through property chains to offer context-relevant suggestions for nested segments.

**Command Name Completion**: Offers the `@Command` names defined in the active ViewModel when typing inside `@command(...)` or a `before=`/`after=` parameter, and its `@GlobalCommand` names inside `@global-command(...)`; the item's type text names the annotation. Only the active ViewModel is listed, so a global command handled by another ViewModel is not offered. It prioritizes explicit command values defined in Java annotations over method names and offers each name of a multi-name annotation once. A name typed without quotes, such as `@command(sa|)`, is wrapped in single quotes to maintain correct ZUL syntax; a name typed inside quotes, such as `@command('sa|')` or `before='sa|'` in `@save`/`@load`, keeps those quotes and gets no second pair.

**Scope Variable Completion**: Intelligent completion at the root of a binding expression that suggests available variables from different ZK scopes. This includes the ViewModel ID, template variables declared via `<template var="...">` (defaulting to `each`), and custom pass-down attributes from enclosing `<apply>` tags, while correctly excluding internal ZK system attributes.


---

## Feature & Implementation Mapping

| Feature Area | Key Implementation Classes | BDD Feature File |
|--------------|----------------------------|------------------|
| **MVVM Property Navigation** | [ZkBindingReferenceProvider](../zkidea/src/main/java/org/zkoss/zkidea/reference/ZkBindingReferenceProvider.java), [ViewModelPropertyReference](../zkidea/src/main/java/org/zkoss/zkidea/reference/ViewModelPropertyReference.java) | [binding_property_navigation.feature](../zkidea/src/test/resources/features/binding_property_navigation.feature) |
| **ViewModel Property Completion** | [MVVMAnnotationCompletionProvider](../zkidea/src/main/java/org/zkoss/zkidea/completion/MVVMAnnotationCompletionProvider.java), [ZulDomUtil](../zkidea/src/main/java/org/zkoss/zkidea/dom/ZulDomUtil.java) | [vm-property-completion.feature](../zkidea/src/test/resources/features/vm-property-completion.feature) |
| **ViewModel ID Navigation** | [ZkBindingReferenceProvider](../zkidea/src/main/java/org/zkoss/zkidea/reference/ZkBindingReferenceProvider.java), [ViewModelIdReference](../zkidea/src/main/java/org/zkoss/zkidea/reference/ViewModelIdReference.java) | [viewmodel-id-navigation.dsl.feature](../zkidea/src/test/resources/features/viewmodel-id-navigation.dsl.feature) |
| **ViewModel Hint Comment** | [ZulDomUtil](../zkidea/src/main/java/org/zkoss/zkidea/dom/ZulDomUtil.java) (`resolveViewModelClass`, `findHintClassNameRange`), [ViewModelHintReferenceContributor](../zkidea/src/main/java/org/zkoss/zkidea/reference/ViewModelHintReferenceContributor.java), [ViewModelHintAnnotator](../zkidea/src/main/java/org/zkoss/zkidea/reference/ViewModelHintAnnotator.java) | [viewmodel-hint-comment.feature](../zkidea/src/test/resources/features/viewmodel-hint-comment.feature) |
| **Command Binding Navigation** | [ZkBindingReferenceProvider](../zkidea/src/main/java/org/zkoss/zkidea/reference/ZkBindingReferenceProvider.java), [ZkCommandReference](../zkidea/src/main/java/org/zkoss/zkidea/reference/ZkCommandReference.java), [UnquotedCommandNameReference](../zkidea/src/main/java/org/zkoss/zkidea/reference/UnquotedCommandNameReference.java) | [command-binding-navigation.feature](../zkidea/src/test/resources/features/command-binding-navigation.feature) |
| **Command Name Completion** | [MVVMAnnotationCompletionProvider](../zkidea/src/main/java/org/zkoss/zkidea/completion/MVVMAnnotationCompletionProvider.java) | [command-name-completion.feature](../zkidea/src/test/resources/features/command-name-completion.feature) |
| **Template URI Support** | [ZkTemplateUriReferenceProvider](../zkidea/src/main/java/org/zkoss/zkidea/reference/ZkTemplateUriReferenceProvider.java), `ZulWebRootResolver` | [template-uri-navigation.feature](../zkidea/src/test/resources/features/template-uri-navigation.feature) |
| **Scope Variable Completion** | [ZulScopeVarCompletionContributor](../zkidea/src/main/java/org/zkoss/zkidea/completion/ZulScopeVarCompletionContributor.java) | [scope-var-completion.feature](../zkidea/src/test/resources/features/scope-var-completion.feature) |
| **ZUL Tag Navigation** | [ZulTagGotoHandler](../zkidea/src/main/java/org/zkoss/zkidea/actions/ZulTagGotoHandler.java) | N/A |

---

## Technical Details

### Reference Resolution Flow
1. **Detection**: `ZkBindingReferenceContributor` registers providers for `XmlAttributeValue`.
2. **Parsing**: `ZkBindingReferenceProvider` uses regex to extract annotations and property chains.
3. **Context**: `ZulDomUtil` locates the nearest `viewModel` declaration and resolves the root class with `resolveViewModelClass(XmlTag)`: the `@init('...')` literal first, then the ViewModel hint comment.
4. **Resolution**: `ViewModelPropertyReference` resolves property names to Java `PsiMethod` (getters) using IntelliJ's indexing.

### Deep Type Propagation
When a multi-segment chain is encountered (e.g., `vm.user.name`), the plugin resolves the return type of each segment to provide completion for the next:
*   `vm` → `MyViewModel`
*   `user` → `User` class (via `MyViewModel.getUser()`)
*   `name` → suggestion from `User` class

#### Generic type substitution

Getters are frequently inherited from a generic base class. To resolve the chain past
such a getter, the plugin substitutes type parameters along the inheritance chain rather
than reading the raw declared return type. For example:

```
class CrewModel        { String getName(); }
abstract class GenericVM<T> { T getModel(); }   // getter declared on the generic base
class CrewVM extends GenericVM<CrewModel> { }   // binds T = CrewModel
```

For `vm.model.name`, `getModel()` declares the return type as the type variable `T`.
`ZulDomUtil.substituteReturnType(owner, ownerSubstitutor, method)` maps `T` to the type
argument bound by the concrete ViewModel (`CrewModel`) using
`TypeConversionUtil.getSuperClassSubstitutor`, and `ZulDomUtil.substitutorOf(type)` carries
the resulting substitutor to the next segment so deeper generic chains keep resolving. Both
`ZkBindingReferenceProvider` (navigation/highlighting) and the `ZulDomUtil` chain walkers
(collection element / model type inference) use this path. The substitution falls back to
the raw return type if the hierarchy cannot be analysed, so resolution never regresses.

For more details, see the original implementation notes in the respective feature files.
