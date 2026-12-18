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

A `null` argument shows as nothing; a value that does not read as its type shows as it is (a formatter never throws). The local time zone is the device's (Flutter, Codename One), the browser's (React, TeaVM) or the server's (Vaadin, SWT).

`GenerateMessages` (`br.com.wdc.store.scripts`) writes, from the catalog:

| File | For |
|------|-----|
| `src/main/java/br/com/wdc/store/i18n/StoreMessages.java` | Java: a constant per key, `language(tag)`, `text(tag, key)`, `format(tag, key, args)`, `message(tag, wire)`, `numberText`/`dateText`/`dateTimeText` (Java 8 syntax, no `java.time`) |
| `src/main/java/br/com/wdc/store/i18n/Messages.java` | Java: one factory per key with a parameter per placeholder, typed by it (`Messages.errorSigninTooManySeconds(30)`) |
| `remote.shell.cn1/common/.../cn1/i18n/StoreMessages.java` | Codename One (the same class) |
| `remote.shell.react/src/scripts/generated/messages.ts` | React: `languageOf`, `text`, `translate`, `numberText`/`dateText`/`dateTimeText`, `MessageKey` |
| `remote.shell.flutter/flutter.commons/lib/src/generated/messages.dart` | Flutter: `languageOf`, `text`, `translate`, `numberText`/`dateText`/`dateTimeText`, `MessageKeys` |

To add or change a text: edit the JSON of **every** language, run the generator (see the scripts README), rebuild the clients. `MessagesCatalogTest` fails while a language misses a key, a key's placeholders or their types differ between languages, or the generated files are stale.
