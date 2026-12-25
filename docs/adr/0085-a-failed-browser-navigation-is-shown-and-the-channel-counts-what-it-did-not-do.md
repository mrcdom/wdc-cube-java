# 0085. A failed browser navigation is shown, and the channel counts what it did not do

- **Date:** 2026-12-24
- **Status:** Accepted

## Context

A review of 2026-12-24 of the remote channel found:

- **A navigation the browser asked for that failed was only a line in the log.** The page's start (event `-1`) and a move of the browser's history (`-2`) caught the failure and logged it as a warning; the navigation was undone, and the user saw the screen before it with nothing said.
- **A key moving between the persistent scopes left its old value behind.** Writing in the secure view a key held in the plain one sent the new value to the client's secure scope and nothing to the plain one, so the old value could stay in the clear in the browser's storage. Removing the key through the view that did not hold it sent the removal to the wrong scope.
- **A removal was a mark, `"\0"`, kept in the same map as the values**, so a value `"\0"` was taken for a removal.
- **The browser's secure storage** kept an entry it could not decipher (another key's, or damaged) forever, let a value stored before overwrite one written while the stored values were being read, and did not check that IndexedDB exists.
- **The host's message count took a message not carried out for one that was**: one it could not read was not counted at all, and a handshake refused for its version or its key counted as a success.
- **Small things at the edges:** the page and the session id kept each their own copy of the no-cache headers, and the handshake's answers were written from a `HashMap`, their fields in no fixed order.

## Decision

- **A failed browser navigation is the application's unexpected error.** The start catches it, shows it through `alertUnexpectedError`, and still sends every view; a move of the history lets it reach the event's guard, which shows it as any failed event.
- **A key that moves between `persistent` and `persistent-secure` is removed from the scope it leaves**, in the same delta, and a removal goes to the scope that holds the key.
- **A change not sent yet is an object of its own**, a value or `null` for the removal, compared by identity; `takeChanges` answers `null` for a removal, as the wire does. A value is a value, whatever its text.
- **The secure storage of the browser removes an entry that does not decipher**, keeps what was written or removed while the stored values were read, and works in memory when there is no IndexedDB, as when there is no Web Crypto.
- **Every message is counted, and one not carried out is a failure**: unreadable, a handshake refused for its version or its key, one before an accepted handshake, a session full, one whose handling fails. A client that drops while it is answered is routine.
- **The session id's answer reuses the page's no-cache headers** (`IndexHtmlController.noCache`), and the handshake's answers keep their fields in order: `requestId`, `serverKey`, `protocol`; the refusal `requestId`, `error`, `protocols`.
- `RemoteAppSecurity.withEncodedKey` and `newEncodedKey` stay, with no caller here: they are public API of the framework, for a host that keeps its own signing key.

## Consequences

- `FailedBrowserNavigationTest` fails a start and a history move and checks the alert; `RemoteClientStorageTest` moves keys both ways and stores a value `"\0"`; `MessageCountTest` counts an unreadable message and two refused handshakes as failed, an accepted one as not, and reads the answers' field order; the bridge's `encryptedLocalStorage.test.ts` covers the entry that does not decipher, the write during the reading and the browser without IndexedDB.
- The protocol document says the same.
