# 0162. A prop is declared with its name

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0156](0156-a-scope-carries-only-props-and-its-declarations-are-checked-once.md); amended by [0167](0167-what-a-presenter-keeps-for-itself-is-its-own-state.md)

## Context

A prop did not know its own name. The remote host learned it by reading the scope's class, once per class, and a message about a prop named it by its place among the scope's props (`CustomerScope, prop 3`). A screen with forty props then says which prop failed only by a count. Reading the class to name the prop would bring reflection back to every host, and TeaVM and Codename One have none.

## Decision

- **Every prop is declared with its name, the property's:** `prop("title")`, `prop("title", "Pets")`, `scopes("rows")`, `errorProp("error")`, `keptProp("notice", "")`, `downloadProp("receipt")`. A field (`field`, `liveField`, `markedField`, `markedLiveField`) takes its name from its `FormParam`, as it already did, and a field's mark is `"<field>Error"`. `Prop.name()` answers it.
- **The scope refuses** a prop with no name, or a blank one, and a name given twice: each prop goes to the client by its own name.
- **The view contract's generator refuses, at build time,** a prop declared under a name that is not its property's, and one no public field holds (`DeclaredEvents`, which reads each scope once). A name copied from another line fails the build, not a client.
- **A message names a prop by its name:** `CartScope.rows`, `CustomerScope.cpfError`.
- **The remote host writes a scope from its props** (`Scope.props()`), each by its name, without reading the class. The views a scope holds are known by the name of the prop that holds them (`ViewIds.of(name, scope)`). A prop that held a scope lets go of it under the name it went by, `"contentViewId"` (`Prop.hasHeldAScope()`).
- **A form's own state** (`FormChecks`'s submitted and changed) is a prop on the scope with no name, so a failed navigation takes it back. No client gets it.

## Consequences

- Every scope declaration says its name twice, once as the field and once as the text. The generator keeps the two in step.
- Nothing reads a scope's class at run time to write it or to name a prop, on any host.
- An application changes each declaration once: `prop()` → `prop("x")`, `prop(v)` → `prop("x", v)`, and the same for the others.
