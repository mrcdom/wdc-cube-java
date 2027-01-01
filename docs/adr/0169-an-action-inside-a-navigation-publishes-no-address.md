# 0169. An action inside a navigation publishes no address

- **Date:** 2027-01-01
- **Status:** Accepted; amends [0045](0045-a-remote-event-is-a-final-field-of-the-scope.md), [0102](0102-an-address-may-take-the-place-of-the-current-history-entry.md) and [0168](0168-a-failed-navigation-leaves-a-load-on-its-way.md)

## Context

An action publishes the address when it ends, since it may have changed what the presenters publish. A presenter may run an action of its own inside `applyParameters`: it runs in the same turn, in the middle of the navigation. Its publication then told the client an address half made:

- on the first navigation, the address of no place;
- on a reused presenter, the new parameters under the place being left. When the navigation failed, that address stayed in the history;
- after a `flipReplacing()`, it took the mark, and the navigation's own address made a new entry.

Under an `UndoProbe` the trial published it too, against what [0168](0168-a-failed-navigation-leaves-a-load-on-its-way.md) says of a trial.

## Decision

**An action that ends inside a navigation, before its composition is accepted, publishes nothing.** The navigation publishes once, when it ends, accepted or undone. Inside means on the navigation's thread.

An action run as an effect of the commit (`afterCommit`) publishes as any other: the composition is the new one by then.

## Consequences

- One navigation is one publication, whatever its presenters run on the way, and a failed one leaves the history as it was.
- `CubeApplication.updateHistory()`, called directly, still publishes at once.
- The tests are in `TestHostTest`.

## Alternatives considered

- **The hosts ignoring a publication while a navigation runs.** Each host would repeat the rule, and the mark of `flipReplacing()` is the application's.
