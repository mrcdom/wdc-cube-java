# 0044. A load runs off the turn of the actions, and its answer comes in a turn of its own

- **Date:** 2026-12-18
- **Status:** Accepted; builds on [0021](0021-actions-run-one-at-a-time.md) and [0039](0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md); amended by [0053](0053-a-load-the-screen-does-not-need-is-complementary.md) (which loads a navigation waits for) and by [0104](0104-a-load-reports-its-progress-while-it-runs.md) (a load that reports its progress); amended by [0168](0168-a-failed-navigation-leaves-a-load-on-its-way.md) (when a start inside a navigation makes the earlier ones stale)

## Context

The actions of one application run one at a time ([0021](0021-actions-run-one-at-a-time.md)). A presenter that loaded from the server did it inside its action or its navigation, holding the turn: while the Home loaded its products and a page of purchases, a click, Back or another page waited, and a remote client got nothing until all of it was done. Doing it right by hand took three things every time ([0039](0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md)): start the load only once the navigation is accepted (`afterCommit`), keep a token so that only the last load's answer is shown, and not show an answer to a presenter already let go of.

## Decision

**A `Delivery` is a call off the turn, with its answer in a turn of its own.** The presenter makes it once, with what to do with the answer and with a failure (`delivery(done, failed)`), and starts it as often as the screen needs (`purchasesLoad.start(() -> new PurchasesPageQuery()...run(session))`). The call runs on a thread of its own; its answer waits for its turn as an action does, and runs guarded as an action does (an unhandled failure reaches `alertUnexpectedError`; the address is republished). A start:

- inside a navigation, waits for the navigation to be accepted (`afterCommit`): a failed navigation starts nothing;
- makes the answers of the earlier starts of the same delivery stale (a counter that only goes up): the page asked last is shown, not the one that came last; `cancel()` does the same without starting;
- has no answer applied once its presenter is released.

**At most four calls of one application run at once**; the others wait off the turn. The host decides where a call runs and where its answer is applied: `startOffTurn` (a virtual thread on the JVM hosts; a green thread under TeaVM; at once in the tests, so they see the answer when the action returns) and `dispatch` (the presenters' executor in SWT, the UI's lock in Vaadin; at once for the remote host and teavm.web).

**A remote client is told more is coming.** The application counts the deliveries whose answers have not been applied; while there are any, each message says `"pending": true`, and the first message after the last one says `"pending": false`, even with nothing else in it. A client holds a navigation's message that says more is coming, and the ones after it, until one does not, or for at most one second, and draws them together: the user sees the screen they were on, then the new one with its data, instead of the new one empty for a moment ([bridge-skeleton-protocol.md §9.3](../bridge-skeleton-protocol.md#93-pending-loads)). A client that ignores the field draws the same screens.

The store's Home loads its products and its purchases this way.

## Consequences

- A slow load no longer holds the other actions of the screen, nor the answer of a navigation.
- The rules of [0039](0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md) for a load come in one call instead of being written in every presenter.
- An answer can come after the user did something else: what `done` reads of the screen is the screen as it is then.
- A presenter's tests see the answer at once (the test application runs the call where it starts); the remote host's own test holds a call to see the message that says more is coming.
- The protocol gains an optional field; clients that do not hold still work.

## Alternatives considered

- **Load in the turn, as before**: simplest, but a slow server holds every action of the screen.
- **A `CompletableFuture` per call**: not under TeaVM, which runs the same presenters in the browser, and it leaves the token, the release and the commit to every caller.
- **Push the loading state in the scopes only** (a `loading` prop per panel): the screen can show it, but a remote client cannot tell a navigation whose data is coming from one that is done, and draws the new screen empty first.
