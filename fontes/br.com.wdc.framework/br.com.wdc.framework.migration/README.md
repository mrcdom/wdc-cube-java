# framework-migration — the schema migrations

`io.github.mrcdom.wdc.java:framework-migration` brings a database made before a change of the schema to the schema of now, each step once ([ADR 0062](../../../docs/adr/0062-the-schema-changes-by-recorded-migrations.md), [ADR 0100](../../../docs/adr/0100-the-generators-and-the-migrations-are-modules-of-the-framework-and-a-message-has-plural-and-select.md)). It runs over jOOQ, on PostgreSQL and on H2.

## A migration

A migration is a name — the class's, unless it says otherwise — and its steps, in order; each step is a name and what it does:

```java
public final class Migration0002PetBirthDate implements Migration {

    private final DSLContext dsl;

    public Migration0002PetBirthDate(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public List<Step> steps() {
        return List.of(Migration.step("step01_addTheBirthDate", this::addTheBirthDate));
    }

    private void addTheBirthDate() {
        dsl.alterTable(EN_PET)
                .addColumnIfNotExists(DSL.field("BIRTH_DATE", SQLDataType.LOCALDATE))
                .execute();
    }
}
```

A step finds out whether there is anything for it to do: the migrations also run on a database the application has just made with its schema of now, where each step changes nothing and is recorded.

## Running them

```java
var dsl = DSL.using(connection, SQLDialect.POSTGRES);
MigrationLog.DEFAULT.create(dsl);                     // EN_MIGRATION_LOG and SQ_MIGRATION_LOG, when missing
new MigrationRunner(connection, dsl).run(List.of(
        new Migration0001Baseline(dsl),
        new Migration0002PetBirthDate(dsl)));
```

- `MigrationRunner` runs each step its log does not hold, and records it in the same transaction: a step that fails leaves nothing recorded and runs again on the next start. On H2 a statement that changes the schema commits by itself.
- One runner at a time: a lock in the JVM, and on PostgreSQL a lock on the log table until the step commits, so the second instance to start finds the step recorded.
- `executedSteps(migrationName)` gives the steps of a migration its log holds.

The framework brings migrations of its own, which an application lists with its own: `FoldedText.migration(dsl)` (`framework-jooq`) makes the database's `wdc_fold`, the function the folded criteria compare with ([ADR 0129](../../../docs/adr/0129-the-folding-of-text-is-one-rule-for-the-database-the-actions-and-the-presentations.md)), and `AuthTables.DEFAULT.migration(dsl)` (`framework-auth`) the session tables.

## The log

`MigrationLog.DEFAULT` is `EN_MIGRATION_LOG` (`ID`, `SCRIPT_NAME`, `STEP_NAME`, `EXECUTED_AT` in UTC; `PK_MIGRATION_LOG`, a step recorded once by `UK_MIGRATION_LOG_STEP`) with the sequence `SQ_MIGRATION_LOG`. An application that names its own passes it to the runner:

```java
var log = MigrationLog.named("APP_MIGRATION_LOG", "APP_MIGRATION_SEQ");  // PK_APP_MIGRATION_LOG, UK_APP_MIGRATION_LOG_STEP
log.create(dsl);
new MigrationRunner(connection, dsl, log).run(migrations);
```

A name that is not a plain SQL identifier is refused.
