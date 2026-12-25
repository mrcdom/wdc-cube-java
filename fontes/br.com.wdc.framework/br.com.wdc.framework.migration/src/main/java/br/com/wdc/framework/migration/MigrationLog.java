package br.com.wdc.framework.migration;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.unquotedName;

import java.time.LocalDateTime;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Sequence;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/**
 * Where the migration steps a database has run are recorded: a table with {@code ID}, {@code SCRIPT_NAME},
 * {@code STEP_NAME} and {@code EXECUTED_AT} (UTC), each step once, and the sequence of its ids.
 *
 * <p>
 * The names are unquoted, so each database folds them as it folds the rest of the DDL. {@link #DEFAULT} is
 * {@code EN_MIGRATION_LOG} with {@code SQ_MIGRATION_LOG}; {@link #named} takes others, its constraints named after the
 * table ({@code PK_<table>}, {@code UK_<table>_STEP}).
 * </p>
 */
public record MigrationLog(String table, String sequence, String primaryKey, String uniqueStep) {

    /** {@code EN_MIGRATION_LOG}, {@code SQ_MIGRATION_LOG}, {@code PK_MIGRATION_LOG}, {@code UK_MIGRATION_LOG_STEP}. */
    public static final MigrationLog DEFAULT = new MigrationLog("EN_MIGRATION_LOG", "SQ_MIGRATION_LOG",
            "PK_MIGRATION_LOG", "UK_MIGRATION_LOG_STEP");

    public MigrationLog {
        for (var name : new String[] { table, sequence, primaryKey, uniqueStep }) {
            if (name == null || !name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("A name of the migration log is letters, digits and _: " + name);
            }
        }
    }

    /** A log in {@code table}, its ids from {@code sequence}. */
    public static MigrationLog named(String table, String sequence) {
        return new MigrationLog(table, sequence, "PK_" + table, "UK_" + table + "_STEP");
    }

    Table<Record> tableRef() {
        return DSL.table(unquotedName(table));
    }

    Sequence<Long> sequenceRef() {
        return DSL.sequence(unquotedName(sequence), SQLDataType.BIGINT);
    }

    static final Field<Long> ID = field(unquotedName("ID"), SQLDataType.BIGINT);
    static final Field<String> SCRIPT_NAME = field(unquotedName("SCRIPT_NAME"), SQLDataType.VARCHAR(255));
    static final Field<String> STEP_NAME = field(unquotedName("STEP_NAME"), SQLDataType.VARCHAR(255));
    static final Field<LocalDateTime> EXECUTED_AT = field(unquotedName("EXECUTED_AT"), SQLDataType.LOCALDATETIME);

    /**
     * Makes the table and its sequence, unless there: {@code IF NOT EXISTS}, since two instances may start together on
     * a database made before the log.
     */
    public void create(DSLContext dsl) {
        dsl.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    ID BIGINT NOT NULL,
                    SCRIPT_NAME VARCHAR(255) NOT NULL,
                    STEP_NAME VARCHAR(255) NOT NULL,
                    EXECUTED_AT TIMESTAMP NOT NULL,
                    CONSTRAINT %s PRIMARY KEY (ID),
                    CONSTRAINT %s UNIQUE (SCRIPT_NAME, STEP_NAME)
                )""".formatted(table, primaryKey, uniqueStep));
        dsl.execute("CREATE SEQUENCE IF NOT EXISTS " + sequence + " START WITH 1 INCREMENT BY 1");
    }
}
