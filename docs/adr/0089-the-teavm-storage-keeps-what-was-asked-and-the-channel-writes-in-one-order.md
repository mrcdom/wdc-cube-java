# 0089. The TeaVM storage keeps what was asked, and the channel writes in one order

- **Date:** 2026-12-24
- **Status:** Accepted; amends [0085](0085-a-failed-browser-navigation-is-shown-and-the-channel-counts-what-it-did-not-do.md)

## Context

A review of 2026-12-24 of the remote channel found:

- **The ciphered storage of the TeaVM clients** (the remote shell's bridge and `teavm.web`) lacked what [0085](0085-a-failed-browser-navigation-is-shown-and-the-channel-counts-what-it-did-not-do.md) gave the TypeScript one. Its load overwrote what the page wrote or removed meanwhile (a `remove()` came back), an entry that did not decipher stayed in `localStorage` for good, and two writes of a key could reach it in the reverse order of their ciphering. The bridge's copy also read every stored entry with the failed key when IndexedDB was out of reach, as if each were unreadable.
- **The deltas of a message were in no fixed order** (`HashMap`), and the message wrote `pending` before `uri`, where the specification lists the address first.
- **One close of a socket was not quiet**: a session id the host did not make closed the socket without the guard every other close has.
- **The TypeScript bridge's refused session (`4001`)** let go of the socket but left the handshake under way, the first message due, the requests answered and what it held, which every other end of a connection clears or draws.
- **Two gaps between the wake-ups of a flush**, 10 ms and 16 ms, where the shorter one could never be taken: a flush is woken only while a message's events run.

## Decision

- **Both TeaVM storages keep what was asked during their load**: a key written or removed while the stored values are read is not taken from them; an entry that does not decipher is removed, unless it was written again meanwhile; a cipher that finishes writes only when its value is still the key's, so the last value asked for is the one stored. When the key cannot be had, the storage works in memory and leaves what is stored as it is.
- **A message writes its fields in one order**: `requestId`, `serverKey` and `protocol`, `storage` (session, persistent, persistent-secure), `uri`, `pending`, `scopes`, `releasedViews`, `activeViews`.
- **Every close the dispatcher makes is quiet.**
- **A refused session ends the connection as any other end does**, without reconnecting: the page reloads instead.
- **One least gap of 16 ms between the wake-ups** of a session's flush.
- `RemoteAppSecurity.withEncodedKey` and `newEncodedKey` stay, as [0088](0088-a-release-settles-every-delivery-and-the-core-keeps-its-public-api.md) says of the framework's public API.

## Consequences

- `RemoteClientStorageTest.theDeltasGo_session_persistent_thenPersistentSecure_whateverOrderTheyWereMadeIn`; the bridge's `what is held when the session is refused (4001) is applied, and the connection ends as any other`.
- The TeaVM storages run only in a browser, with no unit tests of their own; the browser checks of the TeaVM shell and of `teavm.web` sign in, and so load and write them.
- The protocol's example message shows the order.
