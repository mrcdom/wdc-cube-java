# 0088. A release settles every delivery, and the core keeps its public API

- **Date:** 2026-12-24
- **Status:** Accepted; amends [0084](0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md)

## Context

A review of 2026-12-24 of the core found:

- **Two gaps in stopping the deliveries** ([0084](0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md)). The release interrupted the threads it had copied, outside the monitor they give their slot back with: a pooled thread that had just left its slot could take the interruption to its next task. And a delivery whose call the host never started (`startOffTurn` dropped it) stayed pending for good, so `deliveriesSettled` never came.
- **Every application implemented `createPresenterMap`**, and all of them answered a plain concurrent or hash map.
- **The parser copied the array of a repeated name at each value**, quadratic in the number of values.
- **`setScopeSlot(name, null)` stored a `null`**, which every `copy()` of the intent carried; `getParameterAsCharacter` caught a `NumberFormatException` nothing in it could throw.
- The overloads of `QueryStringParser` that take a charset or bytes, `ReflectArrayCompat.set` and `RemoteAppSecurity.withEncodedKey`/`newEncodedKey` have no caller in this repository but their tests.

## Decision

- **A thread is interrupted under the deliveries' monitor, while it holds its slot**, and a thread that gives its slot back after the release clears an interruption the release sent: it reaches only the call it was meant for.
- **The release settles every counted delivery that is still pending**, the ones whose call never started included; settling is done once per delivery, whoever does it first.
- **`createPresenterMap` answers a `ConcurrentHashMap` by default**; the applications that only repeated it no longer override it.
- **The parser gathers the values of each name, then puts them once**, after any the intent already held, in the order read.
- **`setScopeSlot(name, null)` takes the slot away**; the dead `catch` goes.
- **A presenter shows its scope in one call: `keys.showInParent(this.scope)`.** `CubeIntent.showScope(slotName, scope)` finds the slot offered under that name and hands it the scope, or fails as [0084](0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md) says, naming the place; the keys, the only ones that know the slot's name, give it to their presenters as `showInParent`, in place of `parentSlot().setScope(...)`.
- **The framework's public API stays when this repository does not call it.** The framework is published to Maven Central (`io.github.mrcdom.wdc.java:framework-*`), and its users are outside this repository: a public member is part of what a release promises, and removing it breaks every application that calls it, at compile time or, for one built against an earlier jar, at run time. A member goes when it is wrong, never only because the repository's own code does not reach it. So the parser's overloads, `ReflectArrayCompat.set` and `RemoteAppSecurity.withEncodedKey`/`newEncodedKey` stay, each with its tests; package-private code with no caller still goes.

## Consequences

- `DeliveryTest.aCallTheHostNeverStarted_isSettledByTheRelease` and `aPooledThread_takesNoInterruptionOfTheReleaseToItsNextTask`; `QueryStringParserTest.aNameReadManyTimes_keepsEveryValueInOrder_afterTheOneTheIntentHeld`; `CubeIntentTest.aSlotSetToNull_isTakenAway_andACopyCarriesNoEntryForIt`.
- `CubeIntentTest.showScope_handsTheScopeToTheSlotOffered_andWithoutOne_failsNamingThePlace`; `OwnerSlotTest` still checks the failure for every Store presenter.
- The remote host, Vaadin, SWT, TeaVM, the test applications and the conformance application take the default map.
