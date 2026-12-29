# 0111. Queries get an ambient, folded text, a count with their slice, aggregates, distinct values and joins on demand

- **Date:** 2026-12-27
- **Status:** Accepted; amended by [0129](0129-the-folding-of-text-is-one-rule-for-the-database-the-actions-and-the-presentations.md), and on 2026-12-29 by a page past the last (item 3)

## Context

An application with translated columns, searches that ignore accents, list screens with a total, dashboards and filter pickers wrote each of these by hand over the jOOQ classes, or could not write them through `JsonQuery` at all. A mapping's column could not depend on the request (the user's language picks the column of a translated name), a search for "sao" did not find "São", a page asked its rows and its total in two statements, and there was no way to group, to list a field's values with their counts, or to join a table only for the queries that read it.

## Decision

1. **The ambient of a query.** `QueryAmbient` (`framework-domain`) is a marker interface the application implements with a record of its own (the language, the reference day). A query gets it explicitly, `QUERY.withAmbient(ambient)`, which answers a copy of the query; there is no value bound to a thread. Every callback of a mapping may take the `QueryContext` (`(t, ctx) -> …`, next to `t -> …`), and `ctx.ambient(MyAmbient.class)` reads it, failing, with the query named, when the query was asked without one or with another type.
2. **Folded text.** `TextCriterion.flike`, `containingFolded` and `startingWithFolded` compare after folding both sides: decomposed, the marks removed, a few letters spelled out (ß → ss, æ → ae, ø → o, ł → l…), lower case. `Words.fold` is the rule in Java, and `FoldedText.migration(dsl)` makes the same function in the database, `wdc_fold`: on PostgreSQL in SQL (with `pg_trgm`, and `FoldedText.foldIndex` for a trigram index over `wdc_fold(column)`, which a `LIKE '%…%'` uses), on H2 an alias to `Words.fold`. `matchingWords` finds every word asked at the start of a word of the column (`wdc_words`, a `tsvector` on PostgreSQL with its own `wordsIndex`).
3. **A count with the slice.** `ReadOnlyRepository.fetchAndCount(criteria, offset, limit)` answers `Counted(items, totalItems)`, and `fetchPage` is made of it. Its default asks the two statements; `JsonQuery.fetchAndCount` asks one, the total as a column of each row, and asks the count again only for a slice past the end. `fetchPage` answers a page past the last as the last one, and with no row at all the first, empty; `Page.page()` says which. Only then does it ask again, the last page from the total: past the last, a repository over a `JsonQuery` asks three statements (the empty slice, the count, the last page), and in range one. A list keeps the page it is answered, so an address kept from before, or rows gone since, still show a page, and no caller counts first to bring its page into range.
4. **Aggregates.** `JsonQuery.aggregate(AggregateSpec)` groups by mapped fields or expressions and measures (`Measure`: count, count of distinct, sum, a sum of several fields, average, min, max, the first and the last by another field; each may be filtered, sums and averages rounded to a scale), with `where`, `having`, an order, a limit, and a limit per group (`per`, by `row_number`). It answers `AggregateRow`s read by name.
5. **Distinct values.** `DistinctValuesRepository.distinctValues(field, criteria, options)` lists a field's values with their counts, the blank first, at most a limit and whether there are more; with a text, those that start with it before those that contain it, folded; optionally each with the label of another field. `Criteria.without(criteria, names…)` copies a criteria without the named fields, for a picker that must not filter by itself.
6. **Joins on demand.** A `JsonJoin` declares a table and its condition; a callback asks it through `ctx.join(t, JOIN)`, and the query that reads it gets it once, under its own alias, whatever reads it (a column, a condition, an order, an aggregate).

## Consequences

- A repository with translated columns declares them once in its mapping and gives the ambient with each request; nothing reaches a static or a thread.
- A folded search uses an index on PostgreSQL. On H2 the indexes are not made, and the alias calls Java per row; that is for tests and local runs.
- The fold is the same in Java, on PostgreSQL and on H2 (a test compares every code point of the BMP on PostgreSQL).
- A list screen asks one statement for its page and its total (the Store's page of purchases), and the page it is answered is the one it shows: the Store's Home asks no second page past the last.
- `framework-jooq` depends on `framework-migration`, for the steps of `FoldedText`.

## Alternatives considered

- **The last page in two statements past the last:** a second statement with the last page and its total, its offset worked out in SQL from the count. One statement fewer on a path an address kept from before takes, for a `fetchPage` of its own in `JsonQuery` that every repository overrides beside `fetchAndCount`.

- **A type parameter for the ambient** (`JsonQueryBuilder<B, T, A>`): no class to pass to `ambient`, but every builder and query of every application gains a third type argument, and a child mapping must share its root's.
- **A thread-bound ambient:** no parameter, but a query run off the request's thread (a delivery, a background task) reads someone else's or none, without a word.
- **Folded text only on PostgreSQL:** less to keep, but the tests on H2 could not cover a folded filter.
