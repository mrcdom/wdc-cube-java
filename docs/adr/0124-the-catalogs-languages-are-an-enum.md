# 0124. The catalog's languages are an enum

- **Date:** 2026-12-28
- **Status:** Accepted

## Context

`GenerateMessages` knows the catalog's languages: a folder each, the default first (ADR 0028). It wrote them as
texts: in Java `DEFAULT_LANGUAGE`, `LANGUAGES` (`String[]`) and `language(tag)`, which answers a tag; in TypeScript
`LANGUAGES` and the union `Language`; in Dart `languages`.

An application whose code depends on the language (a column of translated text per language, a collation per
language, what the reader may choose) had no type to name one. It wrote the list again and compared tags as
texts, so a new language compiled while the code that should know about it did not.

## Decision

- **Each application catalog generates an enum of its languages**, beside the tags, the default first:
  - Java: `StoreMessages.Language { EN_US("en-US"), PT_BR("pt-BR") }`, nested in the texts class. It has `tag()`,
    `DEFAULT`, `of(tag)` (the exact tag, `null` for one the catalog does not have) and `match(tag)` (the catalog's
    language for any tag, as `language(tag)` chooses it: `pt` finds `PT_BR`, an unknown one the default).
  - TypeScript, as the view contract writes an enum (ADR 0123): a `const` object and a type of one name,
    `Language.PT_BR`, whose values are the tags. `LANGUAGES` is `Object.values(Language)` and `DEFAULT_LANGUAGE`
    names its constant.
  - Dart: an enum in Dart's case holding the tag, `Language.ptBr.tag`, with `of(tag)` and `match(tag)`.
- **A constant's name is its tag**, upper-cased, with `_` for `-` (`pt-BR` → `PT_BR`, `es-419` → `ES_419`); Dart
  writes it in its own case (`ptBr`). A tag that makes no name is refused.
- **The tag stays what travels.** The texts are found and formatted by tag (`text(tag, key)`, `format(tag, ...)`), and
  `ClientLocale`, `Accept-Language` and `ApiLocales` keep tags. The enum is for the code that decides by language.
- **A module catalog has no enum of its own** (ADR 0117): its languages are some of the application's, and its code
  names the application's `Language`.

## Consequences

- Code that switches over the languages switches over the constants, in a `switch` expression with no `default`: a
  language added to the catalog leaves it without its case, which the compiler reports. A `switch` statement over the
  enum is not checked so, and code that must cover every language does not use one.
- The TypeScript type `Language` is the same union of tags as before, and `LANGUAGES` and `DEFAULT_LANGUAGE` keep their
  names and values, so a client that used them does not change.

## Alternatives considered

- **The enum in place of the texts** (`LANGUAGES` a `Language[]`, `language(tag)` answering the constant). One way
  of naming a language, but the formatting, the locales and the headers work with tags, and each of them would call
  `tag()`.
