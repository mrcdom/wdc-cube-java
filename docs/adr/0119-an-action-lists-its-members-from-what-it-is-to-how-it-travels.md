# 0119. An action lists its members from what it is to how it travels

- **Date:** 2026-12-28
- **Status:** Accepted; amends [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) (the shape of an action)

## Context

ADR 0060 says what an action has: its request fields, its `withXxx`/`xxx()`, the nested `Outcome`, the static `CONTRACT` and its nested `Contract`, and the records only it uses ([0048](0048-an-action-holds-its-own-structures.md)). It does not say in what order they come, and the actions put `Outcome` near the top and `Contract` before the records the action carries:

- **The `Contract` cut the file in two.** The longest and most mechanical part stood between the action's API and the types it carries.
- **References pointed far below.** The `Outcome` named a record (`Receipt`, `PurchasePage`) declared only after the wire mapping.
- **The order of the statics matters.** `CONTRACT` is made when the class loads. A constant its constructor reads, declared after it, is still `null` then, unless it is a compile-time constant.

## Decision

An action's members come in one order, from what the action is to how it travels:

1. **The constants**: the roles (`ROLES`) and the others, then `CONTRACT`, the last of the statics. It is made after every constant it may read.
2. **The request**: its fields, its constructors, each `withXxx` next to its `xxx()` in the order of the fields, then `contract()`.
3. **`Outcome`**: what the action answers.
4. **The types the action carries**: the request's first, in the order of the fields; then the answer's, a type before the types it holds; then what it reports, when it reports ([0116](0116-a-long-action-reports-how-far-it-got-to-its-caller.md)).
5. **`Contract`**: always the last member. Everything it names is declared above it.

This is the common Java order (fields, constructors, methods, then nested types), with one rule of the actions' own: the wire mapping comes last.

## Consequences

- An action reads from top to bottom: what it asks, what it answers, the types of both, and only at the end how it goes over REST.
- Only the members' places change: no signature, contract or byte on the wire. The Store's actions and the framework's session actions follow it.
- The order is a convention, kept by review: no test checks it.
