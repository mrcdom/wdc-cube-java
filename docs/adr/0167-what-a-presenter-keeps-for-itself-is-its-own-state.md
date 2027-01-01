# 0167. What a presenter keeps for itself is its own state, not its scope's

- **Date:** 2027-01-01
- **Status:** Accepted; amends [0107](0107-presenters-are-tested-on-a-test-host.md), [0156](0156-a-scope-carries-only-props-and-its-declarations-are-checked-once.md) and [0162](0162-a-prop-is-declared-with-its-name.md)

## Context

A presenter holds state no view reads: the tabs it made, the record as the server answered it, who it tells of a change. A failed navigation must take it back, and only a prop is taken back ([0037](0037-a-failed-navigation-is-undone-not-walked-back.md)), so applications declared it in the scope, `transient`, and the serializer skipped the modifier.

Since [0162](0162-a-prop-is-declared-with-its-name.md) the remote host writes a scope from its props, without reading the class. The modifier is not seen there, and nothing said so:

- a prop that held presenters was written by their public fields, which lead back to where they started: a `StackOverflowError`, again at each reconnection;
- the server's state reached the browser, in props the generated contract did not have, since the generator still skipped them;
- an application's tests passed, because the test host never wrote a scope.

## Decision

- **What a presenter keeps for itself is a field of the presenter**, a prop made with `state`: `private final Prop<CustomerRow> row = state("row")`, `state("tabs", Map.of())`. A failed navigation takes it back as any prop. It is no prop of the scope (`Scope.props()` does not have it), so it goes to no client and a change to it draws nothing. It may hold anything. Its name is for the messages (`CustomerPresenter.tabs`).
- **A form's own state** (`FormChecks`'s submitted and changed) is made the same way. Every prop has a name now.
- **Every prop of a scope goes to the client.** The generator refuses a `transient` one, and a prop or an event value whose declared type has a presenter, the application or a scope inside a value, at any depth.
- **A value that cannot be written fails with its prop's name.** The serializer refuses a presenter, the application or a scope inside a value, and a value that leads back to itself: `CustomerScope.tabs cannot be written: it holds a DataTab, which is no data`.
- **The test host writes what it draws.** When a navigation is accepted and after each action, `TestHost` writes the scopes on show, from `CubeApplication.rootScope()`, as the remote host would: whole the first time, then what changed. One that cannot be written fails the test. It is always on.

## Consequences

- An application moves each such prop from the scope to its presenter and drops `transient`; its build refuses one left behind.
- `framework-cube-test` depends on `framework-cube-remote-backend`. It is a test dependency, and brings no server code to an application's own modules.
- A session whose scope cannot be written still fails, now with a message that names the prop: a screen with a piece silently left out would be wrong and say nothing. The generator and the test host find it before.

## Alternatives considered

- **A kind of prop in the scope that stays on the server** (`controlProp("tabs")`). It keeps in the scope what is not shown, and every reader of a scope's props would have to know it and leave it out. The defect was one that did not.
- **The serializer honoring `transient` again.** It reads the scope's class at run time, which 0162 removed.
