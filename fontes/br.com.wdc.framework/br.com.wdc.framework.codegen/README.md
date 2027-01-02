# framework-codegen — the generators

`io.github.mrcdom.wdc.java:framework-codegen` holds the generators an application runs from its own scripts module, and the checks its tests run on what they make ([ADR 0100](../../../docs/adr/0100-the-generators-and-the-migrations-are-modules-of-the-framework-and-a-message-has-plural-and-select.md)). It runs on the JVM only; what it writes compiles anywhere the application runs.

| Generator | Reads | Writes |
|-----------|-------|--------|
| `GenerateViewContract` | The presentation's scopes with a `CLASS_ID`, their events, their fields and the structures they carry, the javadoc from the sources | Per top-level scope, its emitter and its state, for TypeScript, Dart and Java clients ([ADR 0051](../../../docs/adr/), [ADR 0099](../../../docs/adr/0099-the-typescript-bridge-has-a-solid-side-and-its-packages-are-named-for-this-port.md)) |
| `GenerateMessages` | A catalog, `<catalog>/<language>/*.json` | The texts and the typed factories in Java, TypeScript and Dart |
| `GenerateDesignTokens` | A W3C `tokens.json`, and `tokens.<mode>.json` beside it | Java, Sass, Dart and CSS (with the modes) |
| `GenerateOpenApi` | The action contracts | The OpenAPI document |
| `GenerateJooqSchema` | A PostgreSQL or H2 database | The jOOQ classes; a `DATE` and a `TIMESTAMP` column bound with no zone (`Zoneless`, ADR 0142) |

Each generator is configured with a `Config` built with `withXxx(...)`, made over the base folder the paths are read from. The first four answer a `GeneratedFiles`:

- `write()` writes the files whose content changed and deletes, under the folders the generator owns, the files nothing makes any more; it answers how many it made, wrote and deleted.
- `problems()` names each file that is stale, missing or left over, and the generator that fixes it; `assertFresh()` fails with them. That is what an application's guard test calls.

## In an application's scripts module

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-codegen</artifactId>
</dependency>
```

One class holds the application's configuration of each generator, and a `main` runs them:

```java
public final class AppCodegen {

    public static void main(String[] args) throws Exception {
        System.out.println(GenerateViewContract.render(viewContract()).write());
        System.out.println(GenerateMessages.render(messages()).write());
        System.out.println(GenerateDesignTokens.render(tokens()).write());
        System.out.println(GenerateOpenApi.render(openApi()).write());
    }

    static Path base() { ... }   // the folder the paths below are under
}
```

### The view contract

```java
new GenerateViewContract.Config(base())
        .withPresentation(AppApplication.class.getPackageName())     // the scopes under this package
        .withClassLoader(AppApplication.class.getClassLoader())
        .withDialogMessage(Message.class)                            // the type of ConfirmScope's and AlertScope's message
        .withSources(Path.of("app.presentation/src/main/java"),      // where the javadoc is read
                Path.of("app.i18n/src/main/java"))
        .withTypeScript(Path.of("../app-web/src/generated/contract")) // one file per top-level scope, at its package's path
        .withBridgeImport("@root/bridge")                            // what the emitters import the bridge from
        .withDart(Path.of("app_flutter/lib/src/generated/contract"))
        .withJava("app.view.swt", Path.of("app.view.swt/src/main/java"));   // <package>.contract.*
```

A client left out is not written. The TypeScript emitters import the bridge import's default export, `bridge`, and call its `setFormField`, `setSecretFormField`, `submit` and `submitSilent`, so a shell maps the import to its own facade (`@root/bridge` → a module that exports the Solid or the React facade as its default). The types of the structures come from the generated files. Beside each scope's TypeScript file, `CartScope.id.ts` exports the scopes' `CLASS_ID`s alone (`CartId`) and imports nothing, for a page that registers views that come on demand ([ADR 0171](../../../docs/adr/0171-the-contract-gives-each-scopes-id-apart-from-its-emitter.md)). `GenerateViewContract.contract(config)` answers the model the files are written from, for checks of its own.

### The texts

```java
new GenerateMessages.Config(base())
        .withCatalog(Path.of("app.i18n/src/main/catalog"))           // <language>/*.json
        .withCatalogLabel("app.i18n/src/main/catalog")               // how the generated files name it
        .withDefaultLanguage("en-US")                                // the default
        .withName("the pet shop")                                    // "The UI texts of the pet shop in each language"
        .withTextsClass("AppMessages")                               // the default is Texts
        .withFactoriesClass("Messages")                              // the default
        .withJavaTexts(Path.of("app.i18n/src/main/java/app/i18n"), "app.i18n")   // repeatable: a copy per Java client
        .withJavaFactories(Path.of("app.i18n/src/main/java/app/i18n"), "app.i18n")
        .withTypeScript(Path.of("../app-web/src/generated/messages.ts"))
        .withDart(Path.of("app_flutter/lib/src/generated/messages.dart"))
        .withDartFormatImport("../utils/format_utils.dart");         // the default
```

The factories use the application's `Message` record, in the factories' package (`record Message(String key, Map<String, Object> args)`, with `Message.of(key, args...)` and `Message.number(...)`). A text may have `{n,number}`, `{d,date}`, `{t,datetime}`, `{m,message}`, and plurals and selects:

```json
"pets.count": "{n, plural, =0 {No pets} one {# pet} many {# pets} other {# pets}}",
"pets.owner": "{g, select, female {Her pets} male {His pets} other {Their pets}}"
```

- A plural shows the branch of the exact number (`=0`, `=1`, ...), else of the number's CLDR category in the language (`zero`, `one`, `two`, `few`, `many`), else `other`; `#` is the number, formatted like `{n,number}`. A select shows the branch the value names, else `other`.
- `other` is required. Each language gives the same placeholders with the same types, branches included; its branches are its own.
- TypeScript reads the categories from `Intl.PluralRules`. Java and Dart carry the rules of the catalog's languages (`PluralRules`: en, de, it, es, fr, pt, pt-PT); another language is refused when the catalog is read.
- The factories take a plural as `Number` (`number` in TypeScript) and a select as `String`.

**Size.** The Java texts class keeps its key constants and its formatting, and each language's texts in nested classes of about 256 keys, a key's class chosen by its hash and loaded the first time a key of it is asked: no generated method grows with the catalog. A catalog takes at most `GenerateMessages.MAX_KEYS` (10,000) keys, because its key constants and its factories are one class each. A larger application splits its texts into module catalogs, one per module of its code:

```java
// the application's catalog: the formatting, the format keys, and the clients' files with every module's texts
new GenerateMessages.Config(base())
        .withCatalog(Path.of("app.i18n/src/main/catalog"))
        .withTextsClass("AppMessages")
        .withJavaTexts(Path.of("app.i18n/src/main/java/app/i18n"), "app.i18n")
        .withJavaFactories(Path.of("app.i18n/src/main/java/app/i18n"), "app.i18n")
        .withModule("finance", Path.of("app.finance/src/main/catalog"))      // repeatable
        .withTypeScript(Path.of("../app-web/src/generated/messages.ts"));

// a module's catalog: every key starts with finance.
new GenerateMessages.Config(base())
        .withCatalog(Path.of("app.finance/src/main/catalog"))
        .withTextsClass("FinanceTexts")
        .withFactoriesClass("FinanceMessages")
        .withModuleOf("app.i18n.AppMessages", "finance")
        .withMessageClass("app.i18n.Message")                                // the application's Message
        .withJavaTexts(Path.of("app.finance/src/main/java/app/finance/i18n"), "app.finance.i18n")
        .withJavaFactories(Path.of("app.finance/src/main/java/app/finance/i18n"), "app.finance.i18n");
```

At start the application adds each module's texts, `AppMessages.add(FinanceTexts.CATALOG)`; from then on `AppMessages.text` and `format` find its keys. A namespace the application's keys use, one added twice, or a language the application's catalog lacks is refused. A module may have fewer languages: its keys show in the default language there.

**The clients.** The TypeScript and the Dart files hold the keys, the default language's texts and the formatting; each other language is a file of its own next to them (`messages.pt-BR.ts`, `messages_pt_br.dart`). `loadLanguage(language)` loads it, a dynamic `import()` or a deferred import, and a client calls it before it draws; until then that language's keys show in the default language. `addTexts(language, texts)` (TypeScript) gives them at once, for a test.

### The design tokens

```java
new GenerateDesignTokens.Config(base())
        .withSource(Path.of("app.design/src/main/tokens/tokens.json"))
        .withSourceLabel("app.design/src/main/tokens/tokens.json")
        .withPrefix("app")                                           // --app-color-primary, $color-primary
        .withClassName("AppTokens")
        .withTitle("The pet shop's design tokens")
        .withJava(Path.of("app.design/src/main/java/app/design"), "app.design")
        .withScss(Path.of("../app-web/src/scss/generated/_tokens.scss"))
        .withDart(Path.of("app_flutter/lib/src/generated/app_tokens.dart"))
        .withCss(Path.of("../app-web/src/styles/generated/tokens.css"))
        .withMode("dark", "[data-theme=\"dark\"]")                    // tokens.dark.json, beside tokens.json
        .withMode("compact", "[data-density=\"compact\"]");          // tokens.compact.json
```

A mode file holds only the tokens that change; it may not name a token the base lacks, or give it another type. The CSS output writes the base under `:root` and each mode under its selector; the other outputs keep the base.

### The OpenAPI document

```java
new GenerateOpenApi.Config(base())
        .withContracts(AppApi.ALL)
        .withInfo(new Info().title("Pet shop API").version("1.0.0").description("..."))
        .withServer("/api")                                          // the default
        .withTag("pet", "The pets of the shop's customers")
        .withCustomizer(document -> { ... })                         // what is no action: a route of its own
        .withTarget(Path.of("../docs/openapi.json"));
```

`GenerateOpenApi.toJson(config)` answers the document without writing it, for a server that serves it.

### The jOOQ classes

```java
GenerateJooqSchema.run(new GenerateJooqSchema.Config(base())
        .withJdbc("jdbc:postgresql://localhost:5432/petshop", "petshop", password)
        .withInputSchema("public")                                   // the default on PostgreSQL; PUBLIC on H2
        .withExcludes("EN_MIGRATION_LOG|SQ_MIGRATION_LOG")
        .withTarget(Path.of("app.persistence/src/main/java"), "app.persistence.scheme"));
```

- The database comes from the URL (`jdbc:postgresql:` → `PostgresDatabase`, `jdbc:h2:` → `H2Database`), or `withDatabase(jooqMetaClass)`. The PostgreSQL driver is the application's dependency.
- `withPrepare(connection -> ...)` runs on the connection first: on a throwaway H2 (`jdbc:h2:mem:...;DB_CLOSE_DELAY=-1`), the application's own schema script.
- `withIncludes(regex)` takes only what it names. The classes carry each table's primary key, inline, and no `Keys` class, foreign keys, indexes or records; each file starts with `// @formatter:off`.

## In an application's tests

```java
class GeneratedCodeTest {

    @Test
    void theViewContractIsFresh() {
        GenerateViewContract.render(AppCodegen.viewContract()).assertFresh();
    }

    @Test
    void theTextsAreFresh() {
        GenerateMessages.render(AppCodegen.messages()).assertFresh();   // and the catalog reads: every check below
    }

    @Test
    void theTokensAreFresh() {
        GenerateDesignTokens.render(AppCodegen.tokens()).assertFresh();
    }

    @Test
    void theApiDocumentIsFresh() {
        GenerateOpenApi.render(AppCodegen.openApi()).assertFresh();
    }

    @Test
    void theScopesStructsAreEqualByValue() {
        ScopeChecks.assertStructsEqualByValue(GenerateViewContract.contract(AppCodegen.viewContract()));
    }

    @Test
    void theKeysClassesAreSound() {
        PlaceKeysCheck.assertSound(Path.of("../app.presentation/src/main/java"), AppApplication.PLACES);
    }
}
```

- `render` of the texts refuses a catalog with a language that misses a key, a key whose placeholders or their types differ across languages (branches included), a plural or select without `other`, a selector twice, an unknown category or type, an unclosed brace, or a language without plural rules.
- `ScopeChecks.structsWithoutValueEquality(contract)` names each structure a scope carries that is not equal by value; `assertStructsEqualByValue` fails with them.
- `PlaceKeysCheck.problems(sources, places, loader)` names what is wrong with the keys classes (the `*Keys.java` under `sources` that are `CubeKeys`): a `PREFIX` that is not two lowercase letters or that two classes share, a name without its prefix or given twice, the intent read or written by name outside a keys class or with a name that is not from its tables, a keys class without a `PLACE` or a place declared twice, places that are not the application's, and a keys class whose place is not a child of the place of the keys it extends; `assertSound` fails with them.
