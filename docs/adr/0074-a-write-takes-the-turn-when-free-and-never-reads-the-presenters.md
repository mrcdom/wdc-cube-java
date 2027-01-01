# 0074. A write takes the turn when it is free, and never reads the presenters

- **Date:** 2026-12-23
- **Status:** Accepted (amends [0071](0071-the-presenters-computed-state-runs-in-a-turn-of-the-actions.md)); amended by [0155](0155-a-session-is-made-without-its-first-navigation-and-a-message-that-does-not-go-gives-back-what-it-took.md): a message kept from going gives back what it took

## Context

[ADR 0071](0071-the-presenters-computed-state-runs-in-a-turn-of-the-actions.md) moved the presenters' derived state to a turn of the actions, and let every write of the remote host go at once, also while an action outside a message holds the turn. Three holes were left in it:

- **The address is presenters' code too.** A write read the address the client shows when it was written, and reading it runs each presenter's `publishParameters` (the Home, the product and the receipt read their own state). Off the turn, that code ran beside an action. So did the one that read the application's address when a signed address failed its check.
- **A navigation could start between the check and the write.** A write off the turn checked that no navigation was under way and then built the message: a navigation that started in between, even one that ended before the message went, could put a screen half built in it, or one its failure undoes.
- **An answer written during a navigation carried part of the screen.** The background flush waits for a navigation to end, but an answer cannot wait: the answer to a keep-alive during a navigation an action outside a message runs carried the views it changed, and the views it released, while the client still showed the old screen.

The address was also given as sent through a mark the write took down after writing it, so a write off the turn could take a publication made while it was written as sent.

## Decision

- **A write runs in a turn of the actions when the turn is free, whole.** Each write of the host — the answer to a message once its events ran, the answer to a handshake, the background flush — tries the turn without waiting (`CubeApplication.tryRunAction`). With it, it computes the derived state first, and then takes and writes the views. When an action holds the turn, the write goes at once without the derived state, which a later write computes (ADR 0071). While a message's events run, the write that shows their progress goes without it, as before.
- **The address is read when the application publishes it.** `RemoteApplicationSupport.updateHistory()` reads and signs the address at once: the application calls it at the end of an action and of a navigation's commit or rollback, in the turn. A write takes the address that was read, and never reads it itself. An address that cannot be read is logged, and the one before stays. The publications are counted: a message carries the address when it was published since the last message that carried it, even if it is the same, and a write that read the count never takes a publication made after it as sent.
- **A signed address that fails its check is replaced in the turn.** The address of the application, which the session goes to then, is read in the same turn as the navigation.
- **A navigation holds the screen back.** `CubeApplication.navigationsStarted()` counts the navigations that started, redirects included. A write reads it before it checks whether a navigation is under way. During one, an answer carries no screen: no views, no views released, no live views, no address; the host asks for a flush after it. Once the message is built, a navigation under way or a count that changed keeps it from going: everything it took is owed again, as after a failed write, and the host asks for a flush. An answer then goes again without the screen, since the client waits for it.

## Consequences

- No presenter code runs beside an action because the host wrote: neither the derived state nor the address (`ComputedStateInTheTurnTest`).
- An answer during a navigation outside its message reaches the client at once and draws nothing half built; the screen follows in the flush after the navigation (`ComputedStateInTheTurnTest`). A message built while a navigation started does not go, and its views go again whole (`FailedWriteTest`).
- A write made with the turn free holds it until the message is sent, socket included: a slow socket delays the session's next action.
- A navigation's commit reads the address before the effects that wait for it run: an effect that changes what `publishParameters` reads is published by the end of the action that ran the navigation.
- A message that did not go because a navigation started is sent again whole, as after a failure: rare, and the same path the host already takes when a write fails.

## Alternatives considered

- **Only the derived state goes to the turn, and the rest of the write is made off it (ADR 0071).** `publishParameters` ran beside an action, and a navigation could start between the host's check and its write.
- **Put back only the views the message took.** Exact, but a second path beside the one a failed write already takes; the race is rare, and resending the screen whole costs one message.
