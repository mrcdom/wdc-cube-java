# 0048. An action holds its own structures; a subject's shared ones are in its `Structs`

- **Date:** 2026-12-18
- **Status:** Accepted; builds on [0041](0041-presenters-reach-the-server-through-actions.md)

## Context

Each subject of the store's API (`product`, `purchase`, `session`) was one package with a file per type: the actions, and next to them every record they take or answer (`PurchaseLine`, `Receipt`, `ReceiptLine`, `Credentials`...) and the subject's error enum. Opening the package showed more data than actions, and nothing said which record belonged to which action.

## Decision

**A subject's package holds its actions and one `XxxStructs`, nothing else.**

- A record only one action takes or answers is nested in that action: `PurchaseCreate.PurchaseLine`, `PurchasesPageQuery.PurchasePage` and its `PurchaseSummary`, `ReceiptQuery.Receipt` and its `ReceiptLine`, `ProductPricesQuery.ProductPrice`, `SignIn.Credentials`, `SignInChallenge.Challenge` and `UserName`.
- What more than one action of the subject uses is nested in the subject's `XxxStructs`, a final class with no instances: `ProductStructs.ProductItem`, `SessionStructs.SignedIn`, `SessionToken`, `SessionUser`.
- The subject's failures are `XxxStructs.Error`. Each error enum declares its subject (`ApiError.subject()`, a literal: a client compiled to JavaScript keeps no class names), and the code is the subject and the item's name: `product.NOT_FOUND`, `purchase.INVALID_ITEM`, `session.INVALID_CREDENTIALS`.
- What every subject shares stays in the framework's `Api` (`Api.Error`).

A record keeps its simple name, so the schemas of `docs/openapi.json` keep theirs.

## Consequences

- The package of a subject lists its actions; the structures of an action are read with it.
- A record that a second action comes to use moves from the action to the subject's `XxxStructs`.
- The code that uses a nested record imports it by its nested name (`import br.com.wdc.store.api.purchase.ReceiptQuery.Receipt;`) and writes the simple name as before.
