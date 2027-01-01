# 0114. An address may take the place of the entries back to where a place began

- **Date:** 2026-12-27
- **Status:** Accepted (amends [0102](0102-an-address-may-take-the-place-of-the-current-history-entry.md)); amended by [0143](0143-a-views-form-is-taken-whole-and-a-page-down-keeps-nothing-of-before.md): a step back the page took holds the newest address, and `uriReplaceUnder` is a list of texts; by [0153](0153-what-a-bridge-takes-and-sends-around-a-drop.md): an address equal to where a step back lands makes no entry; amended by [0168](0168-a-failed-navigation-leaves-a-load-on-its-way.md) (a probe's trial leaves the mark)

## Context

ADR 0102 lets an address take the place of the current history entry, or go back to the entry before when it is that one. That is enough when what goes away is one entry: a dialog closed, a form saved. It is not when an action ends a place that has entries of its own. A record deleted from a dialog over it, after the user opened pages inside it, leaves those pages behind:

1. `list` (the record was opened from here)
2. `record?id=7`
3. `page?id=7` (a page inside the record)
4. `dialog?id=7` (the confirmation)

Going to the list in the place of entry 4 leaves entries 2 and 3. Back goes to a record that no longer exists.

Only the application knows which place an action ends. The client knows only addresses, and the server keeps no history: the browser's Back and Forward change it without the server knowing.

## Decision

- **The application names the place whose entries go too.** `CubeApplication.replaceHistoryEntries(upTo)` marks the next address: it takes the place of the current entry and of the entries just before it whose place is under `upTo` (`getPath().contains(upTo)`). For a navigation, `CubeKeys.flipReplacing(upTo)`: `new CustomerListKeys(app).flipReplacing(CustomerDetailKeys.PLACE)`. A place the application does not list is refused. The host takes the mark once per publication with `takeHistoryReplacement()`, a `HistoryReplace` (`upTo`, `placesUnder`), `null` for a new entry. `replaceHistoryEntry()` is that mark with no place (`HistoryReplace.CURRENT`). `takeHistoryReplace()` stays and gives the same mark as a boolean, for a host that replaces the current entry alone.
- **The host sends the names of the places under it.** With `"uriReplace": true` the remote host sends `"uriReplaceUnder"`: the names of the application's places under `upTo`, `upTo` among them, sorted. The server still keeps no history.
- **Each entry keeps the addresses before it.** A *push* keeps, in `history.state.trail`, the addresses of the entries before the new one: the trail of the entry it was made from, plus that entry's address, the last 32. `history.state.before` is gone; the entry before is the trail's last address.
- **The client counts back and lands.** For a marked address, the client counts the entries at the end of the trail whose place is one of `uriReplaceUnder`. The place is the address's text before its `?`. If the address equals the entry before those, the client goes back to that entry (`history.go(-(n + 1))`). Otherwise it goes back to the earliest of them (`history.go(-n)`), and when that `popstate` comes it writes the address in that entry. Neither `popstate` tells the host anything: the host published that address. With no entry under the place, or without `uriReplaceUnder`, it is ADR 0102's rule.
- **The local hosts and the test host apply the same rule.** teavm.web and Vaadin keep the same trail in `history.state` and land the same way. `TestHost`'s `TestHistory` applies it to its entries with `HistoryReplace.entriesBefore`, so an application test asserts what Back would find (`history().entries()`, `currentIndex()`).

## Consequences

- A record deleted from a dialog over it, after its tabs or its pages, leaves no entry of its own: Back from the list goes where the user was before the record.
- The entries the client went back over stay ahead of it, as with ADR 0102's step back: the browser drops forward entries only on a new *push*, so Forward can still reach them.
- A replace goes back over at most the 32 entries a trail keeps. Each entry's state holds up to 32 addresses.
- A client that does not know `uriReplaceUnder` replaces the current entry alone, as with ADR 0102. A client with no browser history (the Java and Codename One clients) ignores both fields.
- Conformance fixtures `host/15-history-replace-up-to.json` and `client/28-history-replace-up-to.json`. The conformance application gains the places `record`, its child `dialog`, and `other`, and event `9`, which goes to a tab in the place of the entries under `record`.

## Alternatives considered

- **The host sends a count of entries to go back.** The host would need each tab's history, which Back and Forward change without telling it.
- **Each entry keeps its place's path, sent with every address.** Every `uri` would carry a field more, not only the marked one.
