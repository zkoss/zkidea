Feature: ViewModel hint comment
  When a component creates its ViewModel from a runtime expression, such as
  viewModel="@id('vm')@init(arg.viewModel)", the plugin cannot know the class.
  A comment <!-- @init('com.example.UserViewModel') --> as the component's first child
  names the class for the IDE only, so binding navigation and completion keep working.
  ZK ignores the comment at runtime.

  Background:
    Given the class "com.example.UserViewModel" with the property "greetings",
      the property "user" of type "com.example.User" with the property "name",
      and the @Command method "save"

  Rule: The hint names the ViewModel class when @init is a runtime expression
    Example: Navigate from the ViewModel id to the hinted class
      Given a .zul file containing
        """
        <window viewModel="@id('vm')@init(arg.viewModel)">
            <!-- @init('com.example.UserViewModel') -->
            <label value="@load(vm.greetings)"/>
        </window>
        """
      When the user Ctrl+Clicks on "vm"
      Then the editor navigates to the class "com.example.UserViewModel"

    Example: Navigate from a property and a property chain
      Given the same page
      When the user Ctrl+Clicks on "greetings" in "@load(vm.greetings)"
      Then the editor navigates to the method "getGreetings"
      When the user Ctrl+Clicks on "name" in "@load(vm.user.name)"
      Then the editor navigates to the method "getName" of "com.example.User"

    Example: Complete properties of the hinted class
      Given the same page with the binding "@load(vm.)"
      When the user requests completion after "vm."
      Then the suggestions include "greetings" and "user"

    Example: Navigate from a command name
      Given the same page with the binding "@command('save')"
      When the user Ctrl+Clicks on "save"
      Then the editor navigates to the @Command method "save"

  Rule: Only an exact hint in the first-child position counts
    Example: Whitespace before the hint and double quotes are allowed
      Given the hint "<!--  @init( \"com.example.UserViewModel\" )  -->" after blank lines
      When the user Ctrl+Clicks on "vm"
      Then the editor navigates to the class "com.example.UserViewModel"

    Example: A hint after another child is ignored
      Given the hint comes after a <label> child
      When the user Ctrl+Clicks on "vm"
      Then no navigation occurs

    Example: Commented-out markup is not a hint
      Given the first child is "<!-- <window viewModel=\"@init('com.example.UserViewModel')\"/> -->"
      When the user Ctrl+Clicks on "vm"
      Then no navigation occurs

    Example: A hint on a tag without a viewModel attribute is ignored
      Given the hint is the first child of a <div> inside the viewModel component
      When the user Ctrl+Clicks on "vm"
      Then no navigation occurs

    Example: A hint naming a missing class is reported, and vm does not navigate
      Given the hint "<!-- @init('com.example.Missing') -->"
      Then "Missing" in the hint is highlighted as an error
      When the user Ctrl+Clicks on "vm"
      Then no navigation occurs

    Example: Each component reads its own hint
      Given two components, hinted with "com.example.UserViewModel" and "com.example.OtherViewModel"
      When the user Ctrl+Clicks on "vm" in each component
      Then the editor navigates to that component's own class

  Rule: A resolvable @init literal wins; a missing one falls back to the hint
    Example: The literal wins over the hint
      Given viewModel="@id('vm') @init('com.example.UserViewModel')"
      And the hint "<!-- @init('com.example.OtherViewModel') -->"
      When the user Ctrl+Clicks on "vm"
      Then the editor navigates to the class "com.example.UserViewModel"

    Example: A literal naming a missing class falls back to the hint
      Given viewModel="@id('vm') @init('com.example.Missing')"
      And the hint "<!-- @init('com.example.UserViewModel') -->"
      When the user Ctrl+Clicks on "vm"
      Then the editor navigates to the class "com.example.UserViewModel"

  Rule: The class name in the hint is a reference to the class
    Example: Ctrl+Click on the class name in the hint
      Given the hint "<!-- @init('com.example.UserViewModel') -->"
      When the user Ctrl+Clicks on "UserViewModel" in the comment
      Then the editor navigates to the class "com.example.UserViewModel"

    Example: Renaming the class updates the hint
      Given the hint "<!-- @init('com.example.UserViewModel') -->"
      When the user renames the class "UserViewModel" to "AccountViewModel"
      Then the hint reads "<!-- @init('com.example.AccountViewModel') -->"
      And the same text in a comment that is not a hint is unchanged

    Example: Comments that are not hints carry no class reference
      Given the comment "<!-- @init('com.example.UserViewModel') -->" after a <label> child
      And the first-child comment "<!-- see com.example.UserViewModel -->"
      When the user Ctrl+Clicks on "UserViewModel" in either comment
      Then no navigation occurs
