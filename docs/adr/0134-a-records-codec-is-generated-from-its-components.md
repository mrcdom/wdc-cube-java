# 0134. A record's codec is generated from its components, at compile time

- **Date:** 2026-12-29
- **Status:** Accepted (with a list's `nullable`, the same day); amends [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) (the records an action carries no longer write their codecs by hand)

## Context

Every record an action carries has a `static final JsonCodec<Xxx> CODEC`, and each one was written by hand: a `write` that names each component and a `read` that switches over the names. The reason is sound: the contract compiles to TeaVM, which has no reflection, so no codec can read a record's components at run time.

Nearly every one of them only copies field by field. The JSON name is the component's, an unknown name is skipped, a list absent on read is empty, and `null` writes `null`. Beyond that, a few fields are required (`Codecs.required` on both sides) and a few optional ones are left out when `null`. The compiler checks none of it. A name mistyped in `write` or in `read`, a field written and not read, or a new component the codec forgot are found only by a test that sends that very field through the codec. In a larger application the codecs are a quarter of the contract's lines, and its code analysis keeps exceptions only for them: the field names repeated as literals, and the one-case switches.

## Decision

- **A record marked `@JsonRecord` has its codec written by an annotation processor** (`framework-api-processor`) while its module compiles. The processor reads the record's source and writes a class into the record's package, named after the record's enclosing types and its own name, followed by `Codec` (`ProductStructs.ProductItem` → `ProductStructsProductItemCodec`), so two nested records of the same name in one package do not clash. The record hands the codec out, and everything that reads `CODEC` keeps working:

  ```java
  @JsonRecord
  public record ProductItem(Long id, String name, Double price,
          @JsonField(omitNull = true) String description) {
      public static final JsonCodec<ProductItem> CODEC = ProductStructsProductItemCodec.INSTANCE;
  }
  ```

  The generated code is plain Java: one `out.name(...)` and one codec call per component, and a `switch` over the names. It goes to `target/generated-sources`, is not committed, and compiles to TeaVM as a hand-written codec does. A module that declares records takes the processor as a `provided` dependency and compiles with `<proc>full</proc>`, because from JDK 23 on, javac does not run the processors of the classpath unless told to.

- **The defaults are those of the codecs written so far.** The JSON name is the component's; `null` writes `null`; a name the record has no component for is skipped; a list absent or `null` reads as an empty list. A list never holds `null`: a `null` item, written or read, is the field missing (`api.INVALID_INPUT`), as a checkout's line that is no line was.

- **A component's rule, when it is not the default, is `@JsonField` on it.** `required = true` refuses a value that is missing, `null` or a blank text, when the codec writes and when it reads, through `Codecs.required`. `name` is another name in the JSON. `omitNull = true` leaves a `null` out rather than writing it. `nullable = true` makes `null` a value of its own: a list absent or `null` reads as `null`, and `[]` as an empty list. A change whose list may be left out ("`null`: the items stay as they are") declares it, since the default reads a list left out as empty, which would mean "no items now". A component is not both required and nullable. `@JsonRecord(what = "the credentials")` says what the record is in the refusal ("The field 'proof' of the credentials is required"); by default it is the record's name in words (`PurchaseLine` → "the purchase line"). Both annotations are kept at run time, and the OpenAPI writer reads them: a field goes under its JSON name, a required one is listed in its schema's `required`, and a nullable one is a nullable property.

- **The types are the ones the contracts carry.** A text, `Long`, `Integer`, `Boolean` and `Double`; `byte[]`; `LocalDate`, `LocalDateTime` and `LocalTime` as ISO text (`Codecs.DATE`, `DATE_TIME`, `TIME`, through `IsoText`); a `SortTerm<F>` as a request writes it (`Codecs.sortTermOf(F.values())`, `NAME:desc`); an enum, through its own `CODEC` when it has one, or else by name; any type with a static `CODEC`, which is how a record reaches another record, generated or written by hand; and a `List` of any of them. A primitive is refused, because a value of the JSON may be absent. Any other type is a compile error on the component, and so is a record without its `CODEC` field, a generic record, or a private one.

- **A codec is still written by hand when one must be.** A record that does not take `@JsonRecord` keeps its own `CODEC`, and generated codecs reach it like any other. The framework's `ApiErrorBody` stays written by hand: its `params` is a map, and it is left out when empty.

- **The Store's ten records and the framework's seven session records are generated**, the reference an application follows.

## Consequences

- A record's codec cannot drift from its components. A component added, renamed or removed changes the codec at the next compile, and a component of a type with no codec stops the build on that component.
- The wire stays the same: the generated codecs write what the hand-written ones wrote, including the fields left out when `null` (`description`, `productName`, `serverSignature`, `persistentToken`). The OpenAPI document gains the `required` lists that only the codecs knew.
- The generated sources are not in the repository. They are read in `target/generated-sources/annotations`, and the IDE runs the same processor (m2e-apt, in Eclipse and in the VS Code Java extension).
- A list of a generated record may no longer hold a `null` item, and a `null` item that a client sent is refused rather than reaching the implementation.

## Alternatives considered

- **The framework's generator writing committed files**, as the view contract is written. The code would be visible in the repository, but the generator reads the compiled records, so a new record would not compile until its codec existed: its `CODEC` would point at a class not yet written.
- **Reading the rules from `@Schema`** (`requiredMode`, `name`) instead of an annotation of the framework's own. No new annotation would be needed, but the codec would then depend on a documentation annotation of Swagger's.
- **Always writing `null`**, with no `omitNull`. It is one rule fewer, but four fields of the framework and the Store would change on the wire.
