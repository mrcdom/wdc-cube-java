# 0100. The generators and the migrations are modules of the framework, and a message has plural and select

- **Date:** 2026-12-25
- **Status:** Accepted (amended by [0117](0117-a-catalog-of-any-size-compiles-and-a-large-application-splits-it-into-modules.md): where the generated texts are kept, and module catalogs)

## Context

The generators of the view contract, the UI texts, the design tokens, the OpenAPI document and the jOOQ schema, the guard tests that keep their output fresh, and the runner of the schema migrations all lived in the Store's `scripts` module. An application built on the framework had to copy them, and each copy would then drift. A second application needs them with its own folders, its own bridge import, PostgreSQL as its only database, and texts in more languages than the Store.

A text could only fill placeholders (ADR 0042). A count ("1 pet", "3 pets") or a choice by a value ("he", "she", "they") needed one key per form and a choice in the presenter. Each language counts in its own way: Portuguese and French treat 0 as singular, Italian and Spanish do not, and many of them have a form for millions.

## Decision

- **Two modules of the framework,** both JVM only, used from an application's own scripts module and its tests:
  - `framework-codegen` (`io.github.mrcdom.wdc.java:framework-codegen`) holds `GenerateViewContract`, `GenerateMessages`, `GenerateDesignTokens`, `GenerateOpenApi` and `GenerateJooqSchema`. Each one takes a `Config` built with `withXxx(...)` and answers a `GeneratedFiles`: the files it makes, under the folders it owns. `write()` writes only the files that changed and deletes, under those folders, what nothing makes any more. `problems()` and `assertFresh()` are what an application's guard test calls. `ScopeChecks` and `PlaceKeysCheck` are the checks of the scopes' structures and of the places' keys.
  - `framework-migration` (`io.github.mrcdom.wdc.java:framework-migration`) holds `Migration` (a name and its steps), `MigrationRunner`, which runs each step once and records it in the same transaction, and `MigrationLog`, the table that records them: `EN_MIGRATION_LOG` with `SQ_MIGRATION_LOG` unless the application names its own. On PostgreSQL the runner locks the log table, so two instances starting together run each step once.
- **What an application decides goes in the configuration, not in the generator.** For the view contract: the presentation's package and its class loader, the source folders for the docs, and each client's output with its import of the bridge (TypeScript `@root/bridge` unless named, so a shell imports its own facade; Dart `remote_bridge_flutter`). For the texts: the catalog, the default language, the class names, and each output. For the tokens: the prefix, the class name, each output, and the modes. For OpenAPI: the contracts, the info, the tags and a customizer. For jOOQ: the JDBC URL, the database it implies (`jdbc:postgresql:` or `jdbc:h2:`, or one named), the schema, what to include and exclude, a preparation run on the connection first (a throwaway H2 made by the application's migrations), and the target. With a PostgreSQL URL the classes come from that database.
- **A design token may change by mode.** Beside `tokens.json`, `tokens.<mode>.json` holds only the tokens that change in that mode. The CSS output writes the base under `:root` and each mode under the selector its configuration gives (`[data-theme="dark"]`). A mode that names a token the base lacks, or gives it another type, is refused. The other outputs keep the base.
- **A text may hold a plural and a select,** in the ICU form:
  - `{n, plural, =0 {No pets} one {# pet} other {# pets}}` shows the branch of the exact number (`=0`, `=1`, ...), else the branch of the number's plural category in the language (`zero`, `one`, `two`, `few`, `many`), else `other`. `#` inside it is the number, formatted like `{n,number}`.
  - `{g, select, female {She} male {He} other {They}}` shows the branch named by the value, else `other`.
  - Branches hold text with placeholders, and plurals and selects of their own.
  - `other` is required in both. A selector twice, an unknown category, an unclosed brace, or a type outside `number`, `date`, `datetime`, `message`, `plural` and `select` is refused when the catalog is read, naming the language and the key.
  - Each language must give the same placeholders with the same types, branches included.
- **The plural categories come from CLDR,** each runtime in its own way: TypeScript asks `Intl.PluralRules`; the Java and Dart code carries the rules of the catalog's languages, written by the generator from a table it holds (`PluralRules`: English, German, Italian, Spanish, French, Portuguese and European Portuguese). That keeps Java 8, TeaVM and Codename One without a library. A catalog in a language the table lacks is refused, naming it.
- **The factories take the argument's type:** a plural takes a `Number` in Java and a `number` in TypeScript, a select a `String` or a `string`.

## Consequences

- The Store's scripts module keeps only what is the Store's: `StoreCodegen`, which configures and runs each generator (`StoreCodegen [contract] [messages] [tokens] [openapi] [jooq]`), and its migrations. Its tests call `assertFresh()`, `ScopeChecks` and `PlaceKeysCheck`. The view contract, the tokens and the OpenAPI document it makes are the same as before; the texts runtime changed only to read plurals and selects.
- The generators no longer locate the sources from a working directory: an application gives its base folder.
- ADR 0042 still holds for the placeholders and the formats of each language; this record adds plural and select to it.
- Tests: plural and select in en-US, pt-BR and it-IT, in each runtime (`=0`, `=1`, `one`, `many`, `other`, nesting, `#` formatted in the language); a catalog without `other`, or with branches whose placeholders differ across languages, is refused; the token modes; the files written, kept and deleted; the migrations on H2.
