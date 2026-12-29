# 0120. An implementation's shared code has one role per class, grouped by a prefix

- **Date:** 2026-12-28
- **Status:** Accepted; amends [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) (the implementation of an action); amended by [0137](0137-an-implementation-is-made-for-each-call.md) (the implementation is made for each call)

## Context

ADR 0060 gives each action one stateless `XxxImpl`, registered in its subject's `XxxApiImpls`. It says nothing about the code that several implementations of a subject share: how a record is read and mapped to the API's structures, how what a write receives is checked, how an entity is found or refused, a rule that spans entities. With no rule, such classes grow by subject instead of by role:

- **A name that takes in anything.** `Products` or `VisitRows` says "about products" but not what for, so one class ends up holding the mapping, the reading of the request, the lookups and the business rules.
- **Hidden reads.** A static method that calls `XxxRepository.BEAN.get()` does not say, in its signature, that it queries the database.
- **Shared by accident.** A class another subject uses is `public` with nothing saying so, and a rule two subjects need is written twice, since each has only its own class to put it in.
- **Mixed with the actions.** An IDE lists a package by name. `ProductRows` falls between `ProductQueryImpl` and `ProductPriceUpdateImpl`.

## Decision

The code that two or more implementations of a subject share goes in **support classes**. Code only one implementation uses stays in its `XxxImpl`.

- **Where:** in the subject's package (`api.impl.<subject>`), package-private. A subpackage would force them `public`, since Java has no visibility for the package above.
- **Name:** the prefix `Aux`, then the subject, then the role. The prefix keeps them together in the package's listing, apart from the `XxxImpl` and the `XxxApiImpls`; the subject keeps the name unique across the application, for the type search, the imports and the stack traces.

  | Role | Name | What it does |
  |---|---|---|
  | Mapping | `AuxXxxRows` | the projections, and an entity into the API's structure; nothing else |
  | Reading what a write receives | `AuxXxxFieldsReader` | checks and normalizes what a write sends, throwing the errors the action declares |
  | Reading what a query receives | `AuxXxxFilters` | the request's filters as the repository's criteria, and its order |
  | Lookup | `AuxXxxLookup` | finds the entity, or throws the subject's `NOT_FOUND` |
  | A rule | `Aux` + the rule (`AuxSlotCheck`, `AuxStockMovement`) | one rule |

- **Form:**
  - static only when pure: a mapping always is;
  - what reads the repositories is an object made per call. It takes in its constructor what it needs (the repositories, the request's ambient, or the `ApiContext` when it needs the caller) and keeps nothing from one call to the next. A lookup is never pure.
- **One role each.** A class described with an "and" is two. Size is an alarm, not a rule: past about 200 lines, a support class most likely holds more than one role.
- **Shared on purpose.** A support class another subject uses is `public`, and its javadoc names who uses it. What every subject needs goes to the module's common package, with no prefix, since it belongs to the module, not a subject.

## Consequences

- A subject's package lists its support classes first, each named by what it does, then its `XxxApiImpls` and its `XxxImpl`.
- A signature says when the code reads the database: an object made with its repositories, never a static method.
- The Store's `ProductItems`, a pure mapping, is `AuxProductRows`. Nothing changes in the contracts or on the wire.
- The convention is kept by review; no test checks it.

## Alternatives considered

- **The role as a suffix, with no prefix** (`ProductRows`, `VisitLookup`). The usual Java naming, but in the listing the support classes mix with the `XxxImpl`, which is the problem.
- **A subpackage per subject** (`api.impl.product.support`). It separates them in the listing, but the `XxxImpl` reaches them only if they are `public`, which opens them to every subject.
