# br.com.wdc.store.i18n — the UI texts

Every text the WDC Store shows, in each language: [`src/main/catalog/<language>/*.json`](src/main/catalog), key → text with `{placeholders}`, the files of a language merged ([ADR 0028](../../../docs/adr/0028-ui-texts-in-one-catalog.md)). Languages: **en-US** (the default, the repository's) and **pt-BR**. `common.json` holds the texts every technology shares; a technology's own texts are in a file of its own (`landing.json`, ...). Keys are dotted camelCase (`login.signIn`, `error.signin.tooManySeconds`).

**The presentation gives keys; the views translate.** The message of a scope's `error` is a [`Message`](src/main/java/br/com/wdc/store/i18n/Message.java) — a key and its arguments — and each view shows it in the user's language (`message.in(language)`); remotely it travels as `{"key": ..., "args": {...}}` and the client translates it. Dates follow the language (`format.date`, `format.dateTime`); prices stay in US dollars.

**A placeholder declares the type of its argument** ([ADR 0042](../../../docs/adr/0042-message-arguments-are-typed.md)), the same in every language of a key:

| Placeholder | The argument travels as | Shown as (en-US / pt-BR) | Factory parameter |
|-------------|-------------------------|--------------------------|-------------------|
| `{name}` | the text | as it is | `Object` |
| `{name,number}` | a plain decimal: `1234.5`, `-3` | `1,234.5` / `1.234,5` (`format.groupSeparator`, `format.decimalSeparator`; the decimals it has) | `Number` |
| `{name,date}` | an ISO local date: `2026-12-18` | `12/18/2026` / `18/12/2026` (`format.date`) | `java.time.LocalDate` |
| `{name,datetime}` | an ISO instant: `2026-12-18T13:40:00Z` | `format.dateTime`, in the local time zone | `java.time.Instant` |
| `{name,message}` | a nested `{"key", "args"}` | its own text, in the same language | `Message` |
| `{name, plural, …}` | a plain decimal, like `{name,number}` | the branch of the number (below) | `Number` |
| `{name, select, …}` | the text | the branch of the value (below) | `String` |

**Plural and select** ([ADR 0100](../../../docs/adr/0100-the-generators-and-the-migrations-are-modules-of-the-framework-and-a-message-has-plural-and-select.md)) choose a branch, in the ICU form:

```json
"pets.count": "{n, plural, =0 {No pets} one {# pet} other {# pets}}",
"pets.owner": "{g, select, female {Her pets} male {His pets} other {Their pets}}",
"pets.summary": "{g, select, female {She has} other {They have}} {n, plural, one {# pet} other {# pets}}"
```

- A plural shows the branch of the exact number (`=0`, `=1`, `=2`, ...), else the branch of the number's plural category in the language — `zero`, `one`, `two`, `few`, `many`, from CLDR —, else `other`. Inside it, `#` is the number, formatted like `{n,number}`. Categories differ by language: in pt-BR 0 is `one` and 1,000,000 is `many`; in en-US only 1 is `one`; in it-IT 1 is `one`, 0 is `other` and 1,000,000 is `many`.
- A select shows the branch the value names, else `other`.
- A branch is text with placeholders, plurals and selects of its own.
- `other` is required in both. Each language gives the same placeholders with the same types, branches included, but its own branches: pt-BR may need a `many` that en-US does not.

The categories come from `Intl.PluralRules` in TypeScript, and, in Java and Dart, from rules the generator writes for each language of the catalog (`PluralRules` of `framework-codegen`: en, de, it, es, fr, pt, pt-PT); a language without rules is refused when the catalog is read.

A `null` argument shows as nothing; a value that does not read as its type shows as it is (a formatter never throws). The local time zone is the device's (Flutter, Codename One), the browser's (React, TeaVM) or the server's (Vaadin, SWT).

`GenerateMessages` (`framework-codegen`, configured by `StoreCodegen` in `br.com.wdc.store.scripts`) writes, from the catalog:

| File | For |
|------|-----|
| `src/main/java/br/com/wdc/store/i18n/StoreMessages.java` | Java: a constant per key, the `Language` enum (`PT_BR.tag()`, `Language.of(tag)`, `Language.match(tag)`, `Language.DEFAULT`), `language(tag)`, `text(tag, key)`, `format(tag, key, args)`, `message(tag, wire)`, `numberText`/`dateText`/`dateTimeText`, `pluralCategory(tag, value)` (Java 8 syntax, no `java.time`) |
| `src/main/java/br/com/wdc/store/i18n/Messages.java` | Java: one factory per key with a parameter per placeholder, typed by it (`Messages.errorSigninTooManySeconds(30)`) |
| `remote.shell.cn1/common/.../cn1/i18n/StoreMessages.java` | Codename One (the same class) |
| `remote.shell.react/src/scripts/generated/messages.ts` | React: the `Language` const object and type (`Language.PT_BR`), `languageOf`, `text`, `translate`, `numberText`/`dateText`/`dateTimeText`, `pluralCategory`, `MessageKey` |
| `remote.shell.flutter/flutter.commons/lib/src/generated/messages.dart` | Flutter: the `Language` enum (`Language.ptBr.tag`), `languageOf`, `text`, `translate`, `numberText`/`dateText`/`dateTimeText`, `pluralCategory`, `MessageKeys` |
| `remote.shell.react/src/scripts/generated/messages.pt-BR.ts`, `remote.shell.flutter/flutter.commons/lib/src/generated/messages_pt_br.dart` | Each language but the default, in a file of its own, loaded by `loadLanguage(language)` before the client draws (React: `LANGUAGE_LOADED`; Flutter: `await StoreI18n.init()`) |

The Java keeps each language's texts in nested classes of about 256 keys, loaded when asked. A catalog takes at most 10,000 keys; a larger application splits its texts into module catalogs and adds each one at start (`StoreMessages.add(FinanceTexts.CATALOG)`; ADR 0117). Code that decides by language compares the `Language` constants, never the tag (ADR 0124).

To add or change a text: edit the JSON of **every** language, run the generator (see the scripts README), rebuild the clients. `MessagesCatalogTest` fails while a language misses a key, a key's placeholders or their types differ between languages, a plural or a select lacks `other`, a text does not parse, or the generated files are stale.
