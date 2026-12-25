# 0104. A load reports its progress while it runs

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0044](0044-a-load-runs-off-the-turn-of-the-actions.md)

## Context

A `Delivery` ([0044](0044-a-load-runs-off-the-turn-of-the-actions.md)) hands its presenter one thing: the answer, or the failure. A long call has steps the screen should tell as they happen: an import that reads thousands of rows ("1,200 of 5,000"), a payment that connects and then authorizes, an image read from the client and then saved. Writing a prop from the call's thread breaks the turn of the actions. Running an action from there (`app.runAction(...)`) keeps the turn, but loses what a delivery guarantees: nothing for a released presenter, nothing for a start no longer the last, and nothing after the answer. A long call also had no way to know that its answer was no longer wanted, so it could not stop early.

## Decision

**A delivery made with `reporting(progressed)` hands its call a `Progress`, and each report goes to `progressed` as the answer goes to `done`.**

```java
private final Delivery.Reporting<ImportSummary, ImportProgress> csvImport = delivery(this::imported,
        this::importFailed)
        .reporting(this::importProgressed);

this.csvImport.start(progress -> {
    for (var row : rows) {
        if (!progress.wanted()) {
            return null;
        }
        ...
        progress.report(new ImportProgress(done, total));
    }
    return summary;
});
```

- **The same guards as the answer.** A report is applied in a turn of the actions, guarded as an action is (a failure of `progressed` goes where an action's goes). It is not applied for a released presenter, for a start that a later start or `cancel()` made stale, or once the start's answer came.
- **Reports are merged.** A report that comes before the turn of the one before it takes its place: the newest wins. The call does not wait for the turn; the report's turn is asked for from a thread of its own.
- **The call can see it is no longer wanted.** `progress.wanted()` is `false` after a later start, `cancel()`, the answer, or the presenter's release, so a long call can stop early. A release still interrupts the call's thread, as before.
- **What a navigation waits for does not change.** A counted delivery is pending until its answer, not until its reports. A remote client gets each report as any other change, in a background write. A load that shows its progress on the screen it opens is usually `complementary()` ([0053](0053-a-load-the-screen-does-not-need-is-complementary.md)), so the screen is drawn at once.
- `Delivery<T>` is unchanged. `reporting(...)` gives a `Delivery.Reporting<T, P>`, typed by what the call reports, with `start`, `cancel` and `complementary`.

The Store's product screen tells the step the image being sent is at: "Reading the image..." while the client sends it, then "Saving the image..." while the server saves it (`ProductScope.imageProgress`).

## Consequences

- A long call tells the screen how far it got with the guarantees of the answer, and no presenter writes them again.
- A report that comes after its call was cancelled or answered is dropped. The last reports before the answer may never be shown; the answer is what the screen ends with.
- A report costs a turn of the actions and, remotely, a write of what changed. Merging keeps that bounded when a call reports faster than the screen can draw.
- A presenter's test that wants to see a report holds the calls off the turn and runs them in the order it chooses (the Store's test application has `holdOffTurn()`).

## Alternatives considered

- **`app.runAction(...)` from the call**: works today, but every presenter has to write the guards again, and a stale call's progress overwrites the current one's.
- **A second type parameter on `Delivery`** (`Delivery<T, P>`): one class, but every delivery that reports nothing would carry a type it does not use.
- **Every report applied, none merged**: the screen would draw steps it no longer needs, and a call that reports often would queue turns behind it.
