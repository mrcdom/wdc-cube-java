# 0140. The background work runs on a few threads, and a cancel does not interrupt

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0110](0110-the-background-work-gets-its-scheduler.md)

## Context

A server hands one scheduler to all its background work ([0110](0110-the-background-work-gets-its-scheduler.md)): the remote sessions' flush every 50 ms and their expiry, the notices to every live view, the sign-in's eviction, the tasks of the actions that report, and the presenters' timers. `ThreadScheduledExecutor.ofVirtualThreads` ran them all on one thread, so a slow task (an expiry over a large table, a flush waiting for a session's lock) held up the sending of every other session until it ended.

Removing a registration cancelled the task by interrupting a run in progress, so a flush cut in the middle of a socket's write could leave it half written. `close()` stopped the service with the JDK's default policy, which still runs a delayed task that had not started yet, and waits for it; its javadoc said that what was scheduled no longer ran.

The remote registry's start scheduled its two tasks one after the other. When the second failed, the first stayed scheduled and the registry stayed marked as started, and a start's clean-up removed whatever registration the registry held then, which could be a later start's.

## Decision

- **`ofVirtualThreads(name)` runs on four virtual threads**: a slow task leaves the others theirs. A periodic task never overlaps itself: a run longer than its period makes the next one late.
- **Removing a registration does not interrupt a run in progress**: the task runs no more, and the run ends as it would. The Vaadin host's scheduler does the same, as the SWT host's did.
- **`close()` runs nothing more**, a delayed task included, and waits only for the runs in progress. A cancelled task leaves the queue at once.
- **A start of the remote registry is whole or nothing**: one that fails halfway takes back what it scheduled and leaves the registry not started. Each start has a token, and its clean-up stops that start only, never a later one.

## Consequences

- A slow task in the background costs one thread of four, not the sending of every session.
- A task that must stop at once checks a flag of its own; an interrupt no longer reaches it.
- Tests: `ThreadScheduledExecutorTest.aSlowTask_doesNotHoldUpAPeriodicOne`, `aPeriodicTask_neverOverlapsItself`, `aRemovedRegistration_doesNotInterruptTheRunInProgress`, `aDelayedTask_doesNotRunAfterClose_andCloseDoesNotWaitForIt`; `RemoteApplicationRegistryTest.aStartThatFailsHalfway_undoesWhatItScheduled_andCanStartAgain`, `theCleanUpOfAnEarlierStart_runLate_leavesALaterOneRunning`.

## Alternatives considered

- **A scheduler per kind of work** (one for the flush, one for the expiry): each part would make and close its own, which is what [0110](0110-the-background-work-gets-its-scheduler.md) took away.
- **Keep one thread and correct the javadoc**: the slow task would still hold up every session's flush.
