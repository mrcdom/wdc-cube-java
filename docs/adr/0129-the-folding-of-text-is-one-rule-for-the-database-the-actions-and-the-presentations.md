# 0129. The folding of text is one rule for the database, the actions and the presentations

- **Date:** 2026-12-29
- **Status:** Accepted; amended by [0142](0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md) (a word's length, the same everywhere; the functions written again by a step of their own); amends [0111](0111-queries-get-an-ambient-folded-text-counts-aggregates-and-joins.md)

## Context

The folding of text ([0111](0111-queries-get-an-ambient-folded-text-counts-aggregates-and-joins.md)), `Words.fold` and `Words.matches`, lived in `framework-domain`, which a presentation's classpath does not hold ([0046](0046-the-client-side-holds-no-server-code.md)). A presenter that searched a list it already held folded by a rule of its own, or not at all. The pet shop's point of sale folded with its own `Normalizer` code, which missed `ß` and the ligatures, and its stock screen only lowered the case, so `racao` found `Ração` in the products' list (the database's search) and not in the stock levels it had loaded.

Moving the rule to `framework-commons` puts it where a presentation can reach it. But the rule takes the marks off through `java.text.Normalizer`, which TeaVM does not have: a presentation that folds would not compile in the browser.

## Decision

The rule lives in `framework-commons`: `br.com.wdc.framework.commons.lang.Words` (`fold`, `split`, `matches`, `matchesText`, `isWordCharacter`, `FOLDS`). It is one rule for the database's `wdc_fold`, the actions' criteria and the presentations.

The marks come off through a `Words.Decomposer`: a text's canonical decomposition (NFD), its combining marks removed.

- **`Words.TABLE`, the default**, runs anywhere. It is a table of the 4,520 code points whose decomposition, marks removed, is not themselves, made from the JVM's `Normalizer`, plus Hangul's rule for the syllables. `FoldTableTest` writes the table and proves it equals the `Normalizer` for every code point. A newer Java (a newer Unicode) makes it fail: it is written again with `-Dwdc.fold.write=true` and committed.
- **`NormalizerDecomposer.INSTANCE`, of `framework-domain`**, is the JVM's `Normalizer`. Loading the domain's `Words` installs it, and every JVM host installs it at start, beside its scheduler: `Words.useDecomposer(NormalizerDecomposer.INSTANCE)`. TeaVM never sees the class.
- The characters of a word are tested by code point (`isWordCharacter`: a letter or a digit, `\p{L}\p{N}`), with no regular expression. A test proves it equals the pattern the SQL is written from, for every code point.

`framework-domain`'s `Words` keeps the criteria's names, over the commons' rule, and what the database's functions are written from (`MARK`, `WORD_CHARACTER`). H2's alias stays on it.

```java
// a presenter searching a list it holds
var asked = Words.split(this.scope.search.get());
var shown = this.levels.stream()
        .filter(level -> Words.matches(level.productName(), asked))
        .toList();
```

## Consequences

- A presentation folds as the database does, on the server and in the browser.
- The Codename One shell runs no presentation (its presenters run on the server), so it needs nothing.
- A JVM host that does not install the `Normalizer` still folds the same text, through the table.

## Alternatives considered

- **Move the rule as it is, over the `Normalizer`:** less code, but no presenter that folds would compile in teavm.web.
- **The table everywhere:** the same text, proven, but the JVM would stop using its own `Normalizer`.
- **Find the `Normalizer`'s decomposer by `Class.forName`:** nothing to install at start, but it depends on reflection and on how each compiler treats it.
