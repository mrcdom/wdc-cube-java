# 0079. The application keeps the session's cycle, and the seed writes where it was sent

- **Date:** 2026-12-23
- **Status:** Accepted (amends [0064](0064-the-application-holds-its-places-root-scope-and-dialogs.md))

## Context

A comparison with the same framework on another platform found the Store doing in pieces what is one thing:

- **The session's cycle was spread out.** The login kept the persistent token and undid a sign-in, the Home signed out, the root resumed the session, and the application ended a session the server refused (`expireSession`). Two refusals in a row signed out twice, and navigated twice.
- **The seed wrote through the module's context and repositories** (`StoreDSLContext.BEAN`, `UserRepository.BEAN`...), whatever connection `DBCreate` was given: a test that made a database of its own seeded another.
- **Smaller things** the Store kept for no reason: the Home counted the cart again before each write, the receipt redrew a scope that was new, the login read the name both from its event and from a form field, a presenter slept to show a slow sign-in, the cart answered its live items, an accepted quantity left the earlier message's clear pending, and the product guarded against a failure that cannot happen (adding to a cart in memory).

## Decision

- **`StoreApplication` keeps the session's cycle; the presenters call it.** `startSession(user, persistentToken)` keeps who signed in and the token; `resumeSession()` signs in again with the token, once per run (the root calls it); `undoSignIn()` ends a sign-in whose first screen did not open, keeping the saved cart; `endSession()` is the user's sign-out, which takes the saved cart too; `sessionLost()`, which takes the place of `expireSession`, sends the user to the login, which says why, keeping the saved cart, and does nothing without a user or once the application ended.
- **The seed writes over the connection it is given** (`DBReset.run(connection, dialect)`, called by `DBCreate`): `StoreRepositoryBootstrap.overConnection` makes the Store's repositories over it, with a context of the work's own (`StoreDSLContext.over`, on its thread; `StoreDSLContext.current()` is what the repositories and the security stores read). The rows pass the repositories' rules; the emptying and the sequences are SQL; the seeded purchases keep the price paid back then.
- **The smaller things go:** the Home's `commitComputedState`, the receipt's `changed()`, the login's `@FormField userName` and its sync, `simulateSlowLogin` (and `[simulation]` in the configuration), the product's error 1; the cart answers copies of its items, and an accepted quantity takes back the pending clear, once the navigation is accepted.
- **The wire names of the purchase answers** follow what they are: a receipt has `purchasedAt` and `lines`, a line `productName` and `price`, a purchase in the list `purchasedAt` and `productNames`, and a page's `totalItems` is an `Integer`, like its other counts.

## Consequences

- Tests: `SessionLifecycleTest` (a lost session goes to the login once, told why, keeping the saved cart, and the user signs in again; the user's sign-out takes the saved cart; the login reads the name from its event), `SeedOverConnectionTest`, and in `CartTimerAndListenersTest` the copies and the clear taken back.
- `docs/openapi.json` is generated again with the new names; the scopes' structures (`ReceiptForm`, `ReceiptItem`, `PurchaseInfo`) do not change, nor does the view contract.
