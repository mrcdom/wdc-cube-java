# WDC Framework — Dependencies

**POM-only** module (BOM) that centralizes version management for all external and internal dependencies used by the project.

---

## Purpose

- Ensure consistent versions across all modules (single source of truth).
- Avoid version conflicts between framework modules and application modules.
- Provide `<pluginManagement>` with pinned Maven plugin versions.

## Managed Dependencies

The versions themselves are in [`pom.xml`](pom.xml), the one place they are kept; this page says what is managed.

### External

| Area | Artifacts |
|------|-----------|
| Tests | `junit`, `jqwik`, `junit-vintage-engine` (runs the JUnit 4 tests beside the property tests), `jsoup` |
| Logging | `slf4j-api`, `jcl-over-slf4j`, `logback-classic`, `jboss-logging` |
| Jakarta | `jakarta.servlet-api`, `jakarta.websocket-api`, `jakarta.websocket-client-api`, `jakarta.transaction-api`, `jakarta.xml.bind-api` |
| Data | `h2`, `postgresql`, `jooq`, `jooq-codegen`, `agroal-api`, `agroal-pool`, `agroal-narayana`, `narayana-jta` |
| JSON and OpenAPI | `gson`, `jackson-databind`, `swagger-annotations`, `swagger-models`, `swagger-core` |
| Commons | `commons-lang3`, `commons-text`, `commons-codec`, `commons-io` |

### Internal (`io.github.mrcdom.wdc.java`)

Every module of the framework, at the framework's version: `framework-commons`, `framework-domain`, `framework-persistence`, `framework-jooq`, `framework-migration`, `framework-api`, `framework-api-processor`, `framework-api-server`, `framework-auth`, `framework-cube`, `framework-cube-session`, `framework-cube-test`, `framework-codegen`, and the remote modules (`framework-cube-remote-backend`, `framework-cube-remote-backend-javalin`, `framework-cube-remote-bridge-java`, `framework-cube-remote-bridge-teavm`).

---

## Managed Plugins

Their versions are in [`pom.xml`](pom.xml) too.

- `maven-shade-plugin`
- `maven-jar-plugin`
- `maven-resources-plugin`
- `maven-compiler-plugin` (release = 21)
- `maven-source-plugin`
- `build-helper-maven-plugin`
- `exec-maven-plugin`
- `maven-surefire-plugin`
- `maven-assembly-plugin`
- `maven-antrun-plugin`
- `maven-clean-plugin`
- `maven-war-plugin`
- `maven-ear-plugin`
- `wildfly-maven-plugin`
- `proguard-maven-plugin`

## Usage

Import as parent or via `<dependencyManagement>` with scope `import`:

```xml
<parent>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-dependencies</artifactId>
    <version>2.0.0</version>
</parent>
```
