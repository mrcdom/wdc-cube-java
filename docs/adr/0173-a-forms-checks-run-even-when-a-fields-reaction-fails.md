# 0173. A form's checks run even when a field's reaction fails

- **Date:** 2027-01-02
- **Status:** Accepted; adds to [0132](0132-a-fields-mark-goes-beside-it-and-a-forms-checks-run-as-one.md)

## Context

An input to a field keeps the value typed, runs the presenter's reaction (`onInput`), then the form's checks (`FormChecks`), which also make the form changed. A reaction that failed skipped the checks, while the value typed stayed in the field and on the screen. So the mark of the value before stayed beside the new one, and the form still said it had not changed: a Save it enables stayed off, and a dialog closed without asking.

## Decision

**The checks run, whether the reaction fails or not.** They read the value the field holds. The failure then goes where an action's goes (`onActionFailure`), once. A check that fails too is attached to it (`addSuppressed`).

## Consequences

- The marks and the form's `changed` always speak of the value on the screen.
- A check may read something of the scope the failed reaction did not finish, as it may after a `submit()`.
- An `Error` passes at once, and the checks do not run.
- The test is `FormChecksTest.aReactionThatFails_isTold_andTheFormIsStillMarkedFromTheValueTyped`.

## Alternatives considered

- **Taking the value typed back when the reaction fails.** The user would lose what they typed for a failure that is not theirs.
