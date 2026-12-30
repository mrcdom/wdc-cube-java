# WDC Framework — Commons

Utility library shared by all the other framework modules and by the WDC Store application.

---

## Packages

| Package | Description |
|---------|-------------|
| `codec` | **Base62** encoding |
| `concurrent` | `ScheduledExecutor` — scheduled execution wrapper; `ThreadScheduledExecutor` — a server's, over a `ScheduledExecutorService`, four virtual threads with `ofVirtualThreads(name)`; removing a registration does not interrupt a run, and `close()` runs nothing more (ADRs 0110, 0140); `PerMinuteLimit` — at most so many a minute per key; `ProgressSink` — where a long call reports how far it got (`report`, `wanted`; ADR 0116) |
| `convert` | `DateUtil` — date conversion/formatting |
| `function` | Functional interfaces with exceptions: `ThrowingConsumer`, `ThrowingFunction`, `ThrowingRunnable`, `ThrowingSupplier` |
| `gson` | JSON serialization/deserialization utilities (Gson) |
| `http` | `HttpTransport` — HTTP transport abstraction |
| `lang` | `CoerceUtils` — coercive conversion of primitive types; `Coded`, `IsoText` — a day, a moment and a time as one ISO text each, the seconds always written, and read back (ADR 0131); `SortTerm`, `Spaces`; `Words` — the folding of text and its words, one rule for the database, the actions and the presentations (`fold`, `split`, `matches`, `matchesText`, `hasWord`; a run of `MAX_WORD` characters or more is no word, ADR 0142), its marks taken off by a table made from the `Normalizer` or, installed by a JVM host, the `Normalizer` itself (ADR 0129); the table, `FoldTable`, is generated, and `FoldTableTest` proves it for every code point |
| `locale` | `ClientLocale` — the language and time zone a client tells (ADR 0101) |
| `net` | `TrustedProxies` — the proxies whose `X-Real-IP` is believed (ADR 0073) |
| `log` | Cross-platform logging facade (`Log`, `JulLogFactory`, `Slf4jLogFactory`) |
| `security` | `ChannelCrypto` — the remote channel's primitives: ECDH P-256, HKDF-SHA256, AES-256-GCM, HMAC-SHA256 |
| `serialization` | Extensible binary serialization: `Externalizable`, `EntityGraph`, `ExtensibleObjectInput/Output`, `JsonStream*`, `MapOrList*`, `KeyedEntity`, `SerializationToken` |
| `sql` | `SqlDataSource`, `SqlDataSourceDelegate` — SQL connection abstraction |
| `storage` | `ClientStorage`, `InMemoryClientStorage`, `PreferencesClientStorage`, `EncryptedPreferencesClientStorage` — local key-value storage with AES-256-GCM encryption support |
| `util` | `Defer`, `HasCriteria`, `HasSlice`, `LambdaUtils`, `PageCount` — a list's pages counted from 1 (`pages()`, `clamp(page)`, `offsetOf(page)`; ADR 0130), `Rethrow` |

---

## Usage Highlights

### Cross-platform logging

```java
import br.com.wdc.framework.commons.log.Log;

private static final Log LOG = Log.getLogger(MyClass.class.getSimpleName());
LOG.info("message");
LOG.error("failure: " + ex.getMessage());
```

### Functional interfaces with exceptions

```java
import br.com.wdc.framework.commons.function.ThrowingConsumer;

ThrowingConsumer<String> action = value -> {
    Files.writeString(path, value); // may throw IOException
};
```

---

## Dependencies

- Gson
- SLF4J (when available, via `Slf4jLogFactory`)
- `java.util.logging` (fallback via `JulLogFactory`)

## Maven Coordinates

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-commons</artifactId>
    <version>2.0.0</version>
</dependency>
```
