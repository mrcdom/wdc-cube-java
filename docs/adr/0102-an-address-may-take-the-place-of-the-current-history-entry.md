# 0102. An address may take the place of the current history entry

- **Date:** 2026-12-25
- **Status:** Accepted (amends [0067](0067-a-remote-client-drops-what-the-server-released-and-keeps-one-history-entry-per-step.md)); amended by [0169](0169-an-action-inside-a-navigation-publishes-no-address.md)

## Context

ADR 0067 gives each step of the user's one history entry: its first new address is pushed, the later ones of the same step take its place. Some steps should make no entry at all, because the entry they would leave behind is one Back should not return to:

- a form that saves and opens the record it made: Back would reopen the empty form;
- a dialog closed back to the screen it was opened from: Back would reopen the dialog, and the screen would be in the history twice;
- a tab switched: each tab would be an entry, and Back would walk through them;
- a navigation the application redirects: the address asked for is not where the user is.

Only the application knows which of its navigations these are; the address alone does not say.

## Decision

- **The application marks the next address it publishes.** `CubeApplication.replaceHistoryEntry()` sets a mark; `CubeKeys.flipReplacing()` sets it and navigates (save-then-open, closing a dialog). A presenter that only changes a parameter it publishes (a tab) calls `replaceHistoryEntry()` in its event, and the address the action publishes when it ends takes the mark. The host that writes the address takes the mark with `takeHistoryReplace()`, whether the address changed or not, so it never outlives the address it was set for.
- **The remote host sends `"uriReplace": true` with that address.** It keeps the mark until the address goes out: the first `uri` written after it carries the flag, a redirect inside the marked navigation included; the next address goes without it.
- **The client replaces the entry, or steps back onto it.** `uriReplace` is a *replace* in any step. Each *push* keeps, in `history.state.before`, the address of the entry it was made from; a marked address equal to it makes the client go back one entry (`history.back()`) instead, so the same destination is never two entries in a row. The `popstate` that Back brings finds the page at its path already and sends nothing to the host. The server keeps no history of its own: the client alone knows the entry before.
- **A client that does not know the flag adds the entry, as before.** While a Back or Forward waits for its answer, the answer takes the entry's place anyway.
- **The local hosts follow the same rule.** teavm.web and Vaadin take the mark in their `updateHistory`, replace the entry or step back, and ignore the `popstate` of their own step back.
- **The Store uses it once:** the receipt shown after a purchase takes the place of the cart, so Back from the receipt does not return to the cart just bought.

## Consequences

- No two entries for one destination, and no entry for a form already saved; the server stays out of the browser's history.
- A client without a browser history (the Java and Codename One clients) ignores the flag.
- Conformance fixtures `host/12-history-replace.json` and `client/26-history-replace.json`; the conformance app gains a tab (events `4` and `5`, the redirect `moved` → `there`).
