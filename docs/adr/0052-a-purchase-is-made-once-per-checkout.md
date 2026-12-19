# 0052. A purchase is made once per checkout

- **Date:** 2026-12-19
- **Status:** Accepted; amends [0032](0032-a-call-is-carried-out-once.md) (what a lost answer of a purchase leads to)

## Context

A call is carried out once per `X-Request-Id` (ADR 0032): a copy the HTTP client sends again on its own, right after the first, on the connection it has, gets the first one's answer. That covers the copy, not the user. When the answer of a purchase is lost (the network drops after the server committed it), the screen tells the user the purchase did not go through; the user clicks Checkout again, and that click is another call, with another id: the store buys it all a second time. The answers kept for the ids also live in one instance's memory, for two minutes, so a click that reaches the other instance, or comes later, would not find them anyway.

## Decision

**The client names each checkout.** The cart makes an id for its checkout at its first attempt to buy and keeps it until the cart changes or the purchase is made; a failed attempt keeps it. `PurchaseCreate` sends it with the lines: its body is a `Checkout` (`checkoutId`, 1 to 64 letters, digits, `-` or `_`; `lines`). The id lives with the cart in memory, not across a page reload.

**The server keeps it with the purchase.** `EN_PURCHASE.CHECKOUT_ID`, unique per user (`UK_PURCHASE_CHECKOUT (USERID, CHECKOUT_ID)`), is the id of the checkout that made the purchase. `PurchaseCreateImpl` first looks for the user's purchase of that checkout (`PurchaseRepository.idOfCheckout`) and answers it when there is one, buying nothing; otherwise it records the purchase with its checkout id in the insert itself (`insertForCheckout`), in the action's one transaction: `INSERT … ON CONFLICT (USERID, CHECKOUT_ID) DO NOTHING`. A copy of the checkout that arrives while the first is still being recorded passes the lookup, and its insert meets the first one's row: it waits for that transaction and, once it committed, records nothing; the copy then reads the first one's purchase and answers it. A purchase is two statements before its items (the lookup and the insert), with no lock beyond the unique key's. H2 runs the clause as a `MERGE`, which fails on a copy committed while it waited instead of doing nothing; there the repository takes that failure as the conflict (a failed statement does not end an H2 transaction) and reads the copy the same way.

**A checkout id is the user's own.** The same id from another user is another checkout; the buyer is still the session's user.

## Consequences

- A lost answer and a new click make one purchase, on either instance, at any time: the id is in the database.
- A cart changed after a failed attempt is another purchase; the same cart, with the same quantities, is the same one.
- The purchase's body changes shape (an object, where it was a list of lines): a client of the REST API sends a checkout id with every purchase. `docs/openapi.json` declares it, with its pattern.
- A database from before gets the column and the constraint when `DBCreate` runs; its purchases keep no checkout id.
- `X-Request-Id` stays: it covers every write, the copies an HTTP client sends by itself included.

## Alternatives considered

- **Hold the user's row (`SELECT … FOR UPDATE`) before the lookup**, so that the checkouts of one user run one after the other: correct too, and portable without a conflict clause, but two statements more per purchase (the lock, and an update of the checkout id after the insert).
- **Keep the request id across the user's clicks**: the answers kept for it live in one instance's memory, for two minutes; a click that reaches the other instance, or after a restart, would buy again.
- **Compare the new purchase with the user's last one** (same lines within some minutes): a user who buys the same thing twice on purpose would be refused, and the window is a guess.
