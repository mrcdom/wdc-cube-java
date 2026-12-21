# 0053. A load the screen does not need is complementary

- **Date:** 2026-12-21
- **Status:** Accepted; amends [0044](0044-a-load-runs-off-the-turn-of-the-actions.md) (which loads a navigation waits for)

## Context

A load runs off the turn of the actions (ADR 0044), and while any is pending a remote client is told so (`"pending": true`): it holds a navigation's message, up to a second, so the new screen arrives with its data instead of empty. Every load counted: a screen that only completes itself with some of its data (a history beside the main content) held the navigation for it as well. The hold matters when what the screen shows, or the step that follows it, depends on what the load brings; data that only completes the screen can come after it.

Whether a screen needs a load is known to the presenter that starts it, not to the client: the client sees only the address, and the same place may need its data or not, as may a change of place.

## Decision

**The presenter says which loads complete the screen.** A `Delivery` made with `.complementary()` is not counted among the loads pending (`CubeApplication.deliveriesPending`): a remote client draws the navigation at once, and the answer goes as any change does, in a message of its own. Every other load is counted, as before, and holds the navigation.

**A complementary load starts as any other.** It starts once the navigation that asked for it is accepted (`afterCommit`): a composition that fails loads nothing. A later start makes the earlier answers stale, and a released presenter gets none.

In the Store, the Home's purchase history is complementary; its products are not.

## Consequences

- The hold stays where the screen needs it, and is decided where that is known.
- A screen drawn before a complementary load answers shows what it has until then: its view draws that state as any other.
- The clients do not change: they still hold what comes with `"pending": true`.

## Alternatives considered

- **Hold only when the place changes**, judged by the client from the address (the part before `?`): it decides by the shape of the address, not by what the screen needs; a change of parameters on one place may need its data, and a change of place may not.
- **Start the complementary load in a step after the navigation**, outside `Delivery`: the presenter would have to find that step, and keep the guards (accepted navigation, stale answers, released presenter) by hand.
