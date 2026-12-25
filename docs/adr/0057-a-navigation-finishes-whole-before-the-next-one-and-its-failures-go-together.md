# 0057. A navigation finishes whole before the next one, and its failures go together

- **Date:** 2026-12-22
- **Status:** Accepted; amends [0037](0037-a-failed-navigation-is-undone-not-walked-back.md), [0039](0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md) and [0045](0045-a-remote-event-is-a-final-field-of-the-scope.md)

## Context

Several gaps in the core of the cube showed up when its behavior was compared, rule by rule, with a second implementation of the same architecture:

- **A failure hid another.** On the way back, a history update that failed replaced the navigation's own failure, and a prop that failed to come back (what draws it threw) stopped the props after it. After the commit, a failing history update replaced a failing listener's.
- **The slot was given back too early.** It was given back before the effects ran ([0039](0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md)), so an effect that navigated ran a navigation in the middle of the other effects.
- **A navigation asked during another was always a redirect.** A call from another thread (a UI technology calling `go()` directly) interrupted the navigation in progress, which had nothing to do with it.
- **The presenter map was changed in place.** For an instant, a reader off the turn found neither composition.
- **A prop could be missed.** The background writing of a remote host does not take the turn of the actions. A prop stamped after its value was in place could be read in between: the old stamp hid the change from that writing, and the new one from the next.
- **An event's failure skipped its presenter.** It went to the application's `alertUnexpectedError`, while an action's went to the presenter's `onActionFailure`, and the address was republished outside a `finally`.
- **A segment redrew its owner** while nothing drew it, and reached its application by walking up its owners.

## Decision

- **Failures go together.** Every step of the way back runs whatever failed before it: the release of what the navigation made, each prop given back (one by one), the history, the slot. The navigation's own failure is thrown, the others suppressed in it. After the commit, the release, the listeners, the history and the effects all run; the first failure is thrown, the others suppressed in it.
- **The slot is given back last.** The new presenter map, the release of what was left out, the listeners, the history and the effects all run while the accepted navigation still holds the slot. Nothing changed from then on is journaled.
- **A navigation asked during another:**
  - on its thread, before the commit (a presenter in `applyParameters`), is a redirect, as before;
  - on its thread, after the commit (a listener, the history, an effect), runs once the slot is given back. `navigate` returns `true` meanwhile, and the last one asked is the one that runs;
  - on another thread, it waits for the slot. Only the last one that waits goes on; an earlier one gives up (`false`), and so does the one that waits when the navigation it waited for fails.
- **The presenter map is replaced whole.** A reader finds either the old map or the new one.
- **A change is marked while it is made.** `Prop.set`, `touch` and the undo first set the prop's stamp to `Long.MAX_VALUE`, then the value, then the new stamp; `Scope.update()` does the same with the scope's. A writing that reads the prop meanwhile takes it, whatever value it finds. If that was the old value, the new stamp is later than the writing's, and the new value goes the next time.
- **An event is an action of its presenter.** A scope knows the presenter it belongs to: the one made with it, or, for a segment or a row, the one of the scope that first held it. An event's failure goes to that presenter's `onActionFailure`, and the address is republished in a `finally`, for actions too.
- **A scope belongs to its application and its presenter.** They are passed on to every scope held in its props, alone or in a collection, as it comes in. A change redraws only what draws the scope. Until the owner's drawing asks for a segment, nothing draws the segment, and the owner's drawing then draws it as it is.
- **Small guards:**
  - `ScopeError` refuses code 0 (no error is `null`);
  - a dialog's props are set only by `Dialogs`;
  - a place's name refuses blank and `?&#=`;
  - `setSilently` refuses a prop that holds scopes;
  - `CubeIntent.parse` keeps what follows the first `?`;
  - `toString` with no place reads `unknown`;
  - `removeAttribute` replaces `remoteAttribute`;
  - `resolvePlace` resolves a place of another tree by its name.

## Consequences

- The failure a caller gets is the one that started it, with everything that failed after it.
- An effect sees the accepted navigation in the slot. A navigation it asks for runs after every effect.
- A remote client cannot miss a change made during a background writing.
- A screen that handles its own failures (a message area) gets its events' failures too.
