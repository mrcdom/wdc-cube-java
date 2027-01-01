# 0153. What a bridge takes and sends around a drop

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0121](0121-a-page-takes-no-event-while-its-connection-is-down.md) and [0114](0114-an-address-may-take-the-place-of-the-entries-back-to-where-a-place-began.md)

## Context

The four bridges (TypeScript, TeaVM, Flutter, Java) run the same client fixtures, but five behaviors had no fixture. Each bridge did them its own way:

- **Files chosen while down.** A pick of files while the page was not connected kept the files and answered them. The event that would send them was refused, so the files stayed kept for nothing.
- **When the storage is kept.** The TeaVM and Java bridges kept the host's storage changes as the message arrived. A message held for its loads (`"pending": true`) then changed what the page keeps before it showed the screen that went with it.
- **A storage value that is no text.** The TypeScript and Flutter bridges tried to decipher it, or failed on it. The others removed the key, as for `null`.
- **An address while stepping back.** While a step back for `uriReplaceUnder` was on its way, the TypeScript and TeaVM bridges said every address changed the page, even one equal to where the step lands. The next address of the same step then took the place of the entry landed on instead of making a new one.
- **A file's pieces after a drop.** Whether a read that ends after its socket dropped sent anything depended on the bridge. Nothing said whether the pieces went on the old socket, on the new one, or nowhere.

## Decision

- **No pick while down.** A pick of files while the page is not connected keeps none and answers `[]`, as any form input then is refused.
- **The storage is kept when its message is drawn.** It is kept after the message's scopes, and a message held for its loads keeps it when the hold is released. What the page keeps never runs ahead of the screen it shows.
- **A storage value that is no text is a removal.** A number, an object or a boolean removes its key, as `null` and an empty string do, and nothing is deciphered.
- **An address equal to where a step back lands is no address of the user's step.** It makes no entry, and the step's next address is a new entry.
- **A file's pieces go only on the connection that asked for them, while it is the page's.** A piece ready after that socket dropped goes on neither socket, since the host already failed that read. The file stays kept, and a request on the new connection gets it.
- **A page back on screen checks its connection.** The TeaVM bridge sends a keep-alive when the page becomes visible again (`Browser.onVisible`), as the TypeScript bridge does. A socket the system dropped while the page was hidden is found then, not at the next keep-alive.

Fixtures `client/30` to `client/34` hold the first five rules. The runners have three new steps: a file `held` until `releaseFiles`, and `expectChosen` for what a pick answered. Their storage ciphering passes a value that is no text as it is. The visibility check has no fixture, because the format does not model a page's visibility; a TeaVM protocol test holds it.

## Consequences

- Every bridge passes the 34 client fixtures it can run. The Java bridge skips the browser-history fixtures, 33 among them, and 22, since it has neither a history nor a screen of its own. The Codename One shell's bridge runs no fixtures and follows the same rules; of them it lacked only the refusal of a pick while down.
- The Java bridge's `ClientFiles.Kept` reads through a `Source`, and inside its package a `Kept` can be chosen as it is. That is how its runner holds a read.
- [conformance/README.md](../../fontes/br.com.wdc.framework/br.com.wdc.framework.cube.remote/conformance/README.md) and [the protocol](../bridge-skeleton-protocol.md) (§9, §14, §15.4, §16) state the rules.
