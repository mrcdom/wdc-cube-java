# 0158. The Store decides who may in the constructor, shows the client's day, and writes one price

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0050](0050-an-action-for-some-roles-declares-and-checks-them.md) and [0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md); amended by [0163](0163-who-may-is-decided-before-the-transaction.md)

## Context

- **Who may was decided inside the transaction.** The implementations checked the role, or took the session's user, in `run`, after the invoker had opened the call's transaction: a refusal opened and rolled back a transaction for nothing.
- **The checkout asked another implementation.** `PurchaseCreateImpl` checked the products through a static method of `ProductPricesQueryImpl`, so one implementation depended on another's internals.
- **The day of a purchase was each view's.** The Home and the receipt carried the purchase's moment as epoch milliseconds, and each view made the day in the zone it knew: the browser's, the device's, the server's. The receipt's file made it in UTC, so the file could show another day than the screen.
- **The receipt's file wrote texts and prices its own way.** It read the catalog by its keys as text, and had a price formatter of its own, which wrote a negative amount as `$-5.00`.
- **The Store's tests were 71 classes in one package.**

## Decision

- **An implementation decides who may in its constructor.** `context.requireRole(Xxx.ROLES)` is the first line of the constructor of an action for some roles, and an implementation that acts for its user keeps `context.requireUser().userId()` in a final field made there. Both read only the context, so the constructor still reads nothing from the database. A refusal comes before the transaction opens.
- **An implementation reaches the data through the repositories, never through another implementation.** The checkout counts the products it is asked for (`ProductRepository.count`); a missing one is `purchase.PRODUCT_NOT_FOUND`.
- **The presenter makes the day, in the client's time zone.** `PurchaseInfo.date` and `ReceiptForm.date` are a `LocalDate`, made from the moment in `app.clock().getZone()`, and travel as ISO text (`IsoDate` in the clients). Every view formats the day it gets with the language's `format.date`; none makes a day of its own. When the client tells another time zone, `StoreApplication.clientLocaleChanged` has the Home read its page again and the receipt read its purchase again.
- **The receipt's file is written as the screen is.** It takes its texts from the typed messages (`Messages.receiptFileTitle(id)`, `Messages.receiptDate()`, ...) in the user's language, its day from the `ReceiptForm`, and its prices from `Prices.usd` (`presentation`), the formatter the product screen uses too: `$1,234.50`, `-$5.00`.
- **The Store's tests are grouped by area**, a package each: `presentation`, `security`, `service`, `repository`, `schema`, `transaction`, `generated` (the generated code and texts match their sources), `contract` (the action contracts and the OpenAPI document), `hostile`, `fault`. The shared support stays in `util` and `mock`.

## Consequences

- A refused call costs no transaction, and the role or the user is read once per call.
- The screen, the file and every client show the same day, the one of the client's zone, and a client that changes its zone sees the days change.
- The views no longer read epoch milliseconds of a purchase: the remote clients get an ISO day, and the local views a `LocalDate`.
- A test finds its neighbours by what it checks.
