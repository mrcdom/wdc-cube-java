# 0071. The presenters' computed state runs in a turn of the actions

- **Date:** 2026-12-23
- **Status:** Accepted (amended by [0074](0074-a-write-takes-the-turn-when-free-and-never-reads-the-presenters.md))

## Context

What changes in a scope goes to the client as soon as it can: a change starts a delivery, and the background flush gathers what changed within a few milliseconds and writes it, also while something is being carried out. That is how the business tells the user its status close to when it happens. The presentation never deals with concurrency for it: what arrives from outside (a load's answer, a notice of the host's) is scheduled to run in a turn of the actions.

Before it writes, the remote host consolidates the presenters' derived state (`commitComputedState`), so that what it changes goes in the same message. That is the presenters' code (the Home's computes the cart's count), and it ran on the thread of whoever wrote: the background flush, the answer to a message, the answer to a handshake. Only while a message's events ran was it skipped. While an action outside a message held the turn — a load's answer being applied — the presenters' code could run beside it, on another thread.

The answer to a handshake of a session already started was also written inside the dispatcher's lock of the connection, where a takeover by another tab and a close of the connection waited for it.

## Decision

- The derived state is consolidated in a turn of the actions (`CubeApplication.tryRunAction`, which runs only when no action holds the turn or waits for it). When one does, the write does not wait: what changed goes at once, and the derived state goes in a write after the action, which the host asks for.
- What changes in the scopes keeps going as soon as it can, while a message's events run and while an action outside a message runs. The keep-alive is answered at once.
- The answer to a handshake is taken inside the connection's lock (the session's message and write locks, so nothing reaches the connection before it) and written after the dispatcher let go of it.

## Consequences

- No presenter code runs beside an action, whatever writes.
- A write during an action outside a message carries the changes without the derived state; the next write carries it.

## Alternatives considered

- **Every write waits for the turn of the actions.** No write would show an action halfway, but a status the business sets during a long action would wait for its end: the client would hear of it late. Reading the scopes to write them is the host's work, not the presentation's; only the presenters' code needs the turn.
