# 0123. A scope's enum keeps its constants in the view contract

- **Date:** 2026-12-28
- **Status:** Accepted; amends [0051](0051-the-generated-contract-sends-the-events-and-types-the-state.md) (what the contract types); amended by [0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md)

## Context

A scope may hold an enum: a `Prop<AlertSeverity>`, a structure's field of an enum type, a list of one, an event's
value. The host writes an enum by its constant's name (`ScopeSerializer`, `Enum.name()`).

The generated view contract typed every enum as a plain text:

- the TypeScript said `severity?: string`;
- the Dart said `String? get severity`;
- the Java said `String severity()`.

So a view compared texts again. The Store's alert dialog did, in each of its five remote shells:
`SEVERITIES[scope.severity ?? "INFO"]`, `'SUCCESS' => …`, `"WARNING".equals(severity)`. A misspelled constant was no
error, and a constant added or renamed on the server broke no client's build.

An event had no reader for an enum either. A scope wrote its own conversion
(`FormParam.of("p.status", value -> Status.valueOf(...))`), with nothing said about a value that is absent or empty.

## Decision

**An enum is a type of the contract**, like a structure: one file per enum, at the path of its Java package, with its
javadoc and each constant's. It is met wherever the contract meets one: a scope's field, a structure's field, a list's
item, an event's value. Its constants keep their order, and the wire still carries their names.

- **TypeScript:** a `const` object and a type of the same name.

  ```ts
  /** How an alert reads: the views pick its icon and colour from it. */
  export const AlertSeverity = {
    /** Something to know, neither good nor bad. */
    INFO: "INFO",
    SUCCESS: "SUCCESS",
    WARNING: "WARNING",
    ERROR: "ERROR",
  } as const
  export type AlertSeverity = (typeof AlertSeverity)[keyof typeof AlertSeverity]
  ```

  - A view writes `AlertSeverity.ERROR` or the literal `"ERROR"`; the compiler checks both.
  - It lists the constants in order with `Object.values(AlertSeverity)`.
  - A field is `severity?: AlertSeverity`.
- **Dart:** an enum whose constants follow Dart's case, each holding the name the wire carries.
  - `IN_PROGRESS` becomes `inProgress`.
  - A name Dart keeps (`new`, `values`, `index`...) takes the suffix `Value`: `newValue`.
  - Two constants that would get one Dart name stop the generator.
  - `AlertSeverity.of(raw)` reads the wire's value, and `.wire` gives it back. A field is
    `AlertSeverity? get severity`.
- **Java:** an enum with the Java names, `AlertSeverityContract` (the suffix of every contract type), with `of(raw)`.
- **A name the client does not know reads as none** (`null`), in every client, like any value of the wrong kind. A
  view shows it as its default.
- **An event reads one with `FormParam.asEnum(name, Type.class)`**, by its constant's name.
  - An absent value, `null` and `""` read as `null`: none. An "every one" choice sends `""`, and the sender may send
    `null`.
  - Any other name the enum does not have is the client's mistake (`ClientInputException`).
  - The generated sender takes the enum or none: `onFilter(status: Status | null)` in TypeScript,
    `onFilter(Status? status)` in Dart, `onFilter(StatusContract status)` in Java. It sends the constant's name.

## Consequences

- A misspelled constant is a compile error in a view. A constant renamed or removed on the server breaks the views
  that name it, once the contract is generated again (`ViewContractTest` asks for it).
- A constant added on the server is a value the old clients do not know: they read it as none, and show their default.
- The Store's alert dialog reads its severity as the enum in every shell: React, Flutter, the TeaVM and SWT remote
  shells, Codename One and the probe. The TeaVM and SWT shells, which draw it with the framework's own
  `AlertSeverity`, take the constant of the same name.
- `AlertSeverity`'s constants have javadoc now, which every client's contract carries.
- What the wire carries does not change, so a host and a client generated before this still talk.

## Alternatives considered

- **A union of the names and a separate array of them** (`type Status = "DRAFT" | "SENT"`,
  `STATUS_VALUES`). Two names per enum, kept in step by the generator; the `const` object gives both under one.
- **Dart constants with the Java names** (`AlertSeverity.SUCCESS`). They would read alike in every client, but go
  against Dart's naming, which the analysis checks.
- **`""` as the client's mistake.** Stricter, but an HTML select's "every one" option has the value `""`, and no
  constant can be named `""`, so reading it as none loses nothing.
