# 0093. A storage change goes at once, and a handshake attaches only a live session

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0089](0089-the-teavm-storage-keeps-what-was-asked-and-the-channel-writes-in-one-order.md)

## Context

A review of 2026-12-25 of the remote channel found:

- **A change of the client's storage alone was not sent.** `RemoteClientStorage` told no one, and the flush looked only at the views changed and released, the settle and the computed state: a value written by a load's answer, say, waited for the client's next message.
- **The browser storages did not write a value set before their key opened.** The value went to the cache, and the load skipped the key as one asked meanwhile; the next page did not find it. The TeaVM copies took an empty text deciphered for an unreadable entry and removed it, and their `initialize` could run twice.
- **A handshake that ran beside the release** found the session alive, then attached the socket to a session let go of meanwhile, which ignored it: the client got the answer of a session that no longer existed.
- **`lastWakeupNanos` started at 0.** With `System.nanoTime()` near 0, or below it, the first wake-up of `flushSoon` was taken for one too close to the last.
- **The fixtures' matchers in TypeScript, TeaVM and Flutter matched only `releasedViews` as a set**; the README says `activeViews` too.
- **The TypeScript bridge took a delta's entry for one of its own keys** (`app_id`, `app_reloaded_for_session`) and refused it only when it was written.

## Decision

- **The client's storage tells its session of each value set or removed, once it is recorded**, and the session asks for a flush, as for a changed view. The flush and a write outside a request send the storage when it has changes.
- **Once the key opens, the browser storages write each value set during the load** and still held. An empty text is a value. The TeaVM `initialize` runs once: a second call is called back with the first.
- **A handshake attaches the socket in one step with the check that the session lives** (`attachIfLive`). When it does not, `acceptHandshake` answers nothing, the dispatcher forgets the session, and the handshake is answered as one with no session yet: the next message makes it again.
- **`lastWakeupNanos` starts one gap back from its making.**
- **Every matcher takes `releasedViews` and `activeViews` as sets.**
- **The TypeScript bridge refuses its own keys when it reads the delta**, as well as when one is written.

## Consequences

- `ConnectionRaceTest.aChangeOfTheClientsStorageAlone_goesWithTheNextFlush`, `aHandshakeToASessionLetGoOfMeanwhile_attachesNothing_andIsAnsweredAsOneWithNoSession` and `theFirstWakeUp_isNeverTakenForOneTooClose`; `RemoteClientStorageTest.eachValueSetOrRemoved_isTold_afterItIsRecorded`; the TypeScript `encryptedLocalStorage` test of a value set before the key opened, and the `bridgeKeys`, `viewBinding` and `viewGarbageCollector` tests.
- The host fixtures already run over the WebSocket route too (`DispatcherControllerTest`, in the Javalin module).
- The protocol document says when a storage change goes, and that a delta naming a key of the bridge's is refused.
