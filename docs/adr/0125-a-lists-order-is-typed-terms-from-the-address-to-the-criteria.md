# 0125. A list's order is typed terms, from the address to the criteria

- **Date:** 2026-12-28
- **Status:** Accepted; amended by [0130](0130-a-lists-page-is-counted-from-one-in-the-address-and-the-presenter.md); amended by [0144](0144-a-task-is-its-users-and-a-runner-follows-it-where-it-is-told.md)

## Context

The criteria of the Store order by a provisioned ordering, one enum constant that is a whole order (data layer,
"Ordering: provisioned concepts"). A grid that sorts by its columns, one or more, with a direction each, does not
fit one constant: its order is a list of terms (`balance:desc,name:asc`).

Nothing of the framework knew about such an order, so it went as a text, and each layer read it again by rules of
its own: the view built the text, the place's keys split it and checked each field against a list of their own, the
action's contract took a list of texts with another list for its description, and the implementation split it once
more and turned each field into the criteria's by a `switch` over texts. A list's fields were written three times,
kept in step by hand; a field left out of a `switch` fell to its `default`, another order, with no error.

The address has the same need for any enum (a record's tab, a report's period): it is the user's to type and keep,
so it reads what it does not know as none, and its codes are lower case, some of them kept from older addresses
(`7d`).

## Decision

- **A term is `SortTerm<F extends Enum<F>>(F field, boolean descending)`**, in `framework-commons` (`lang`), the one
  type of the criteria, the actions' contract and the scopes. `SortTerm.asc(f)` and `desc(f)` make one.
- **Each layer has its enum of the fields; they keep the same names.** The criteria's (server-side) is the
  repository's to translate into SQL, as any field of the criteria. The contract's travels. `SortTerm.as(terms,
  Target.class)` goes from one to the other by name, with no `switch`; a name the target lacks is the
  application's mistake (`IllegalStateException`, `api.INTERNAL`), which a test of the list finds.
- **An action takes an order with `sortList(name, Fields.values(), max, doc)`**, a query parameter sent once per term:
  `?sort=BALANCE:desc&sort=NAME`, by the contract enum's names (ADR 0123), a term without a direction ascending. A
  field the enum does not have, another direction or more than `max` terms is `api.INVALID_INPUT`, before the
  implementation. The OpenAPI writes an array of strings, `maxItems` the count, each item's `pattern` made of the
  enum's names (`^(BALANCE|NAME)(:(asc|desc))?$`). `ParamType.sortOf(values)` is the term's type, and
  `queryList(...).upTo(n)` bounds any list.
- **The view contract carries a term.** A scope's prop of terms goes out as `{"field": "NAME", "descending": true}`;
  TypeScript `{ field: CustomerSort; descending: boolean }`, Dart and the Java clients a `SortTerm` of their
  contract's runtime (`wire.dart`, `ViewContract`). An event's value of terms is sent as their names,
  comma-separated (`BALANCE:desc,NAME`), and read with `FormParam.asSort(name, Fields.class)`: absent or `""` is no
  terms, a term that does not read is the client's mistake.
- **The address writes an enum's constant by its code.** The code is the name in lower camel case
  (`MEDICAL_NOTES` → `medicalNotes`, `PET_COUNT` → `petCount`), the rule Dart's constants and the catalog's keys
  follow. An enum whose codes must be others implements `Coded` (`framework-commons`, `String code()`) and gives
  each constant its own (`DAYS7("7d")`). `CubeIntent.setParameter(name, constant)` writes it and
  `getParameterAsEnum(name, Type.class, byDefault)` reads it, a code no constant has being the default. A term goes
  by its field's code: `setSortParameter(name, terms)` writes `petCount:desc,name` and `getParameterAsSort(name,
  Fields.class, max)` reads it, dropping what does not read and a field a second time, and keeping at most `max`.
- **A provisioned ordering stays** where a screen offers a few whole orders (the Store's `OrderBy`); terms are for a
  list that sorts by the fields it shows. Either way the repository breaks a tie by the key.

## Consequences

- A list's fields are its contract's enum; a field added to it and not to the criteria's fails the first time it is
  used, and a view that names one it does not have does not compile.
- The parsing of `field:dir` is the framework's, once for a request, once for an event, once for the address.
- The Store does not change: its lists offer provisioned orderings.

## Alternatives considered

- **One text per order** (`?sort=BALANCE:desc,NAME`): the same text as the address, but a second way of sending a
  list next to `queryList`, and the OpenAPI could only describe the whole text.
- **`Coded` always** for an enum in the address: nothing implicit, but every enum would write its codes by hand,
  and a list's fields too.
- **The name lowered** (`pet_count`): one rule and no interface, but the addresses already kept (`7d`, `petCount`)
  would no longer open.
- **A generic structure of the contract** in place of the term's own type: the contract gives each class one type,
  and a list over `CustomerSort` and another over `ProductSort` would be two.
