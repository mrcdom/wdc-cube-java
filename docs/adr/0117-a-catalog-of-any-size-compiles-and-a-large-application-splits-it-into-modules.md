# 0117. A catalog of any size compiles, and a large application splits it into module catalogs

- **Date:** 2026-12-28
- **Status:** Accepted; amends [0100](0100-the-generators-and-the-migrations-are-modules-of-the-framework-and-a-message-has-plural-and-select.md) (where the generated texts are kept)

## Context

`GenerateMessages` wrote the Java texts in one `static {}` block of the texts class: a `HashMap` per language and one `put` per key and language. The JVM takes at most 64 KB of bytecode per method. A catalog of about 1,700 keys in three languages reached that limit, and `javac` refused the generated class ("code too large"): no text could enter the catalog any more.

Splitting the block into several methods only moves the limit. A class holds at most 65,535 constants, and every text is one, so one class stops at about 20,000 texts whatever its methods. The key constants (`CART_TITLE`) and the factories (`Messages.cartTitle()`) are one class each as well: they stop at about 20,000 and 15,000 keys. An application of thousands of screens has tens of thousands of keys.

The clients had the same shape: the TypeScript and the Dart files carried every language's texts, and a browser downloaded all of them before its first screen.

## Decision

- **The Java texts are in blocks.** Each language's texts go in nested classes of about 256 keys each, a key's block chosen by its hash (`String.hashCode`, the same in the JVM, TeaVM and Codename One). A block answers its texts with a `switch` on the key, and is loaded the first time a key of it is asked in its language. No generated method or class grows with the catalog. The texts class keeps its API: the key constants, `LANGUAGES`, `DEFAULT_LANGUAGE`, `language`, `text`, `format` and the fallbacks (the language, then the default language, then the key).
- **A catalog takes at most `MAX_KEYS` (10,000) keys.** The generator refuses a larger one, and says to split it.
- **A large application splits its texts into module catalogs.** A module's catalog is generated with `withModuleOf(rootTextsClass, namespace)`: every key starts with the namespace and a dot. Its texts class holds its key constants, its texts in blocks, and a `CATALOG`. Its factories make the application's `Message` (`withMessageClass`). The application's texts class keeps the formatting and the format keys, and finds a module's keys once its catalog is added at start: `AppTexts.add(FinanceTexts.CATALOG)`. It refuses a namespace its own keys use, one added already, and a language it does not have. A module may have fewer languages: a key it lacks in a language shows in the default language.
- **The clients see one catalog, a language at a time.** The application's catalog lists its modules (`withModule(namespace, catalog)`), and the TypeScript and the Dart carry their texts with its own. The configured file has the keys, the default language's texts and the formatting. Each other language's texts are in a file of their own next to it (`messages.pt-BR.ts`, `messages_pt_br.dart`), loaded by `loadLanguage(language)`: a dynamic `import()` in TypeScript, a deferred import in Dart. Until a language is loaded, its keys show in the default language. A client loads its language before it draws: the Store's React shell waits for `LANGUAGE_LOADED`, and `StoreI18n.init` in Flutter answers a `Future`. `addTexts(language, texts)` gives a language's texts at once, for a test.

## Consequences

- The pet shop's catalog compiles again, and so does one of 10,000 keys in each of any number of languages. An application past that splits its texts by module, as its code already is.
- Only the blocks asked for are loaded in the JVM. A client downloads only its language and the default one.
- The Store's catalog keeps its one module. Its React shell and its Flutter apps load their language before they draw, and the build puts pt-BR in a chunk of its own.
- A view that reads a text before its language is loaded shows the default language's text. A client that changes its language at run time loads it first.
- In TeaVM every block is compiled into the bundle, as all of TeaVM's code is.

## Alternatives considered

- **One method per language and block of keys, in the one class.** It stops at the class's limit of constants, about 20,000 texts.
- **A resource file per language, read at the first use.** It has no limit, but TeaVM and Codename One read resources their own way: each target would need a reader of its own, and TeaVM has to declare the resources in its build.
- **Constants and factories split by the keys' prefix into nested classes of one catalog** (`Messages.Cart.title()`). It scales inside one module, but changes every call in the applications that exist. A large application is split into modules anyway, and a catalog per module follows them.
