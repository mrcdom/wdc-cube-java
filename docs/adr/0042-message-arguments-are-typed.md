# 0042. Message arguments are typed, and the view formats them

- **Date:** 2026-12-18
- **Status:** Accepted; amends [0028](0028-ui-texts-in-one-catalog.md) (a placeholder declares the type of its argument)

## Context

A placeholder of the catalog ([0028](0028-ui-texts-in-one-catalog.md)) took a string: whatever the presenter gave went into the text as it was. A number came out the way Java writes it (`9999` in every language, where pt-BR writes `9.999`), and a date or a time would have had to be formatted by the presenter, in a language it does not know. A message could not carry another message either: an error that wraps a translatable cause had to choose between its own text and the cause's.

## Decision

**A placeholder declares its type in the text**: `{name}` a text, `{name,number}`, `{name,date}`, `{name,datetime}`, `{name,message}`. Every language of a key declares the same placeholders with the same types; `GenerateMessages` refuses the catalog otherwise, and refuses a type it does not know.

**An argument travels as a string, or as a message.** A number is a plain decimal (`1234.5`, `-3`: no exponent, no grouping), a date an ISO local date (`2026-12-18`), a date-time an ISO instant (`2026-12-18T13:40:00Z`). A message argument is a nested `Message`, on the wire a nested `{"key", "args"}`. `Message.args` holds strings and messages.

**The factories are typed by the placeholders**: a text takes any `Object`, a number a `Number`, a date a `java.time.LocalDate`, a date-time a `java.time.Instant`, a message a `Message`; the factory turns the value into its wire string (`Message.number`, `Message.date`, `Message.dateTime`). `java.time` compiles under TeaVM, which runs the presentation in teavm.web: its class library maps `java.time` to a bundled ThreeTen backport.

**The view formats, in the user's language**, in every formatter (`StoreMessages` and its Codename One copy, `messages.ts`, `messages.dart`): a number grouped with the language's separators (`format.groupSeparator`, `format.decimalSeparator`), its decimals as they are; a date with `format.date`; a date-time with `format.dateTime` in the local time zone; a message in the same language, recursively. A value that does not read as its type shows as it is: a formatter never throws.

The local time zone is the device's (Flutter, Codename One), the browser's (React; TeaVM, through `java.util.Calendar`, whose zone TeaVM detects from the browser), or the JVM's where the view runs on the server (Vaadin, SWT).

## Consequences

- A number, a date and a time read the way the user's language writes them, on every view, without the presentation knowing the language.
- An error can carry a translatable cause.
- A presenter that gives a number or a date where the placeholder says so cannot pass the wrong type: the factory does not compile.
- The Java formatter stays in Java 8 syntax without `java.time` or `java.util.regex`, so the same generated code runs on Codename One; it reads the ISO strings by hand.
- The React formatter carries its own copy of the date pattern code: the generated file stays free of imports, so Node runs its tests without the bundler's aliases.

## Alternatives considered

- **Format in the presenter**: no change to the clients, but the presenter would have to know the user's language, which [0028](0028-ui-texts-in-one-catalog.md) keeps out of it.
- **Typed values on the wire** (JSON numbers, epoch milliseconds): smaller, but a JSON number loses the decimals a value has (`1.50`), and an epoch reads as nothing when a value is wrong; a string reads as itself.
- **The types declared in a schema beside the texts**: one more file to keep in step; the text is where a translator sees the placeholder.
- **ICU MessageFormat**: plurals and selects as well, but a library for every technology (none for Codename One) for what the store needs.
