# 0081. The remote channel holds to what it promises

- **Date:** 2026-12-24
- **Status:** Accepted

## Context

A review of 2026-12-24 of the remote channel, host and bridges, found places where it did less than it says:

- **A value ciphered with no connection key waited forever** when the key handshake never completed.
- **The connection key could be exported:** the TypeScript bridge derived it as raw bytes and imported them, and its interface carried `importKey` and `hkdfSha256`, which only that step used.
- **The page's ciphered storage could be written out of order:** two writes to the same key raced, and the earlier one could land last.
- **A message's storage changes were deciphered when they were drawn**, with whatever key was current then, not the key of the connection the message came on.
- **A hello that failed to go out left its socket open**, waiting for an answer to a message never sent; and that failure was taken for a page that cannot be secured.
- **A session id the host refused was kept** until the page reloaded.
- **The page was busy only for a request of the user's:** a navigation held for its pending loads (§9.3 of the protocol) kept the old screen live, though it was about to be replaced, when the navigation did not come from a click (Back, or one the host started). The Flutter and TeaVM bridges already made it busy.
- **The React facade made its coordinator on `configure`**, so a module that imported it before configuring had none; and a parent drawn again drew every child view again.
- **The host's message metric** counted only the messages delivered, not the handshake or a refused one, and it took a disconnection while answering for a failure, recognized by the text of the exception.
- **`no-cache` covered `/` but not `/index.html`**, the same page.
- **Small leftovers:** `NOOP_PROMISE_VOID`, `makeUniqueId`, `hasKey`, the log lines without a common prefix, the Store's "Application removed" log beside the framework's, and a cart snapshot that read a trailing comma as no item.

## Decision

- **A ciphered value waits for the key at most 15 s** (`KEY_TIMEOUT_MS`), then fails with "No secure session with the server".
- **The connection key is never extractable:** HKDF derives the AES-GCM key itself (`deriveKey`, not extractable). `ChannelCrypto` declares only `newKeyAgreement()`.
- **The storage is written in order:** each write of `EncryptedLocalStorage` waits for the one before it, and the last write of a key wins.
- **Storage changes are deciphered as their message arrives**, with the key of its connection, and applied when it is drawn.
- **A hello that fails to go out closes its socket**, and the bridge reconnects; only a key pair that cannot be made stops the page as insecure.
- **A refused session id is deleted before the page reloads.**
- **A held navigation keeps the page busy, whoever started it:** the user does not act on a screen about to be replaced. The spinner rules stay: it appears after 200 ms and goes after ≤15 s.
- **The React facade is made on its first use:** `configure` only records how, and throws after the first use. Each registered view is wrapped in `React.memo`, and draws again when its own scope arrives.
- **The host times every message**, the handshake and a refused one included. A response that could not be sent is a `ResponseNotSent`, and a disconnection is judged by the exception's type and its causes, never by its text. A disconnection is no failure.
- **`no-cache` also covers `/index.html`.**
- **The leftovers go.** Every bridge log line starts with `Remote bridge:`, a wait uses `AbortSignal.timeout`, the framework logs a released session at `debug`, and a cart snapshot reads every item, an empty one too.

## Consequences

- A page whose key handshake never completes fails its ciphered values in 15 s, with a reason the user can act on.
- The storage of a page that writes fast keeps what was written last.
- A Back to a screen whose loads take time shows the spinner, as a click does.
- A shell must call `configure` before anything uses the bridge, as it already did.

## Alternatives considered

- **Busy only for a request of the user's:** it leaves clickable a screen that is about to go, and the three web bridges would have differed.
- **Deciphering on drawing, with the key current then:** it is wrong as soon as a reconnection changes the key between a message's arrival and its drawing.
