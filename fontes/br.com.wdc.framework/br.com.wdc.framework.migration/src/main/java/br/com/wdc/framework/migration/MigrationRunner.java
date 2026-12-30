package br.com.wdc.framework.migration;

import static br.com.wdc.framework.migration.MigrationLog.EXECUTED_AT;
import static br.com.wdc.framework.migration.MigrationLog.ID;
import static br.com.wdc.framework.migration.MigrationLog.SCRIPT_NAME;
import static br.com.wdc.framework.migration.MigrationLog.STEP_NAME;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;

import br.com.wdc.framework.commons.log.Log;

/**
 * Runs the steps of each migration the database has not run yet, in order, each one once, and records each in the
 * log ({@link MigrationLog}, {@code EN_MIGRATION_LOG} unless told another): which migration, which step, and when
 * (UTC). The log is made with {@link MigrationLog#create}.
 *
 * <p>
 * <b>A step and its record are one transaction.</b> A step that fails halfway leaves nothing behind — neither part of
 * its changes nor its record —, so the next start runs it again from the state it expects; and a step is never left
 * done but unrecorded, to be done again. On H2 this holds for the steps that change data: a statement that changes the
 * schema commits by itself there.
 * </p>
 * <p>
 * <b>One runner at a time</b> takes a step: two instances starting together against the same database would both find
 * it not yet run. The second waits for the first and then finds the step recorded. Inside one JVM a lock does it;
 * between processes, on PostgreSQL, a lock on the log held until the step commits; and the log keeps a step once
 * (its unique constraint), so a second record of it fails its transaction.
 * </p>
 * <p>
 * With a connection already inside a transaction (not in autocommit), the steps run in it, and the commit is the
 * caller's.
 * </p>
 * <p>
 * The log is no table of the application: its jOOQ classes leave it out, and it is named here, unquoted, so that each
 * database folds the names as it folds the DDL's.
 * </p>
 */
public final class MigrationRunner {

    private static final Log LOG = Log.getLogger(MigrationRunner.class);

    /** One step at a time in this JVM, whatever the connection. */
    private static final ReentrantLock STEP_LOCK = new ReentrantLock();

    private final Connection connection;
    private final DSLContext dsl;
    private final MigrationLog log;

    /** A runner that records in {@link MigrationLog#DEFAULT}. */
    public MigrationRunner(Connection connection, DSLContext dsl) {
        this(connection, dsl, MigrationLog.DEFAULT);
    }

    /** A runner that records in {@code log}. */
    public MigrationRunner(Connection connection, DSLContext dsl, MigrationLog log) {
        this.connection = connection;
        this.dsl = dsl;
        this.log = log;
    }

    /** Runs the migrations in the order given. */
    public MigrationRunner run(List<? extends Migration> migrations) throws SQLException {
        for (var migration : migrations) {
            run(migration);
        }
        return this;
    }

    /** Runs the steps of {@code migration} not recorded yet, in order. */
    public MigrationRunner run(Migration migration) throws SQLException {
        var scriptName = migration.name();
        var executed = executedSteps(scriptName);
        for (var step : migration.steps()) {
            if (executed.contains(step.name())) {
                LOG.debug("Migration step already run: {}.{}", scriptName, step.name());
                continue;
            }
            boolean ran;
            STEP_LOCK.lock();
            try {
                ran = asOneUnit(() -> {
                    lockTheLog();
                    // looked at again, now that no one else can be running it
                    if (executedSteps(scriptName).contains(step.name())) {
                        return false;
                    }
                    LOG.info("Running migration step: {}.{}", scriptName, step.name());
                    step.work()
                            .run();
                    record(scriptName, step.name());
                    return true;
                });
            } catch (SQLException | RuntimeException e) {
                throw new SQLException("Migration step failed: " + scriptName + "." + step.name(), e);
            } finally {
                STEP_LOCK.unlock();
            }
            if (ran) {
                LOG.info("Migration step done: {}.{}", scriptName, step.name());
            } else {
                LOG.debug("Migration step run by another runner meanwhile: {}.{}", scriptName, step.name());
            }
        }
        return this;
    }

    /** The steps of {@code scriptName} the log holds. */
    public Set<String> executedSteps(String scriptName) {
        return new HashSet<>(dsl.select(STEP_NAME)
                .from(log.tableRef())
                .where(SCRIPT_NAME.eq(scriptName))
                .fetch(STEP_NAME));
    }

    private void record(String scriptName, String stepName) {
        dsl.insertInto(log.tableRef())
                .columns(ID, SCRIPT_NAME, STEP_NAME, EXECUTED_AT)
                .values(DSL.val(dsl.nextval(log.sequenceRef()), ID), DSL.val(scriptName, SCRIPT_NAME), DSL.val(stepName, STEP_NAME),
                        // the time as a text the database reads: jOOQ binds a LocalDateTime through the JVM's zone
                        DSL.cast(DSL.inline(LocalDateTime.now(ZoneOffset.UTC)
                                .truncatedTo(ChronoUnit.MICROS)
                                .toString()
                                .replace('T', ' ')), EXECUTED_AT.getDataType()))
                .execute();
    }

    /** Keeps the other processes' runners out until this transaction ends (PostgreSQL; readers are not held). */
    private void lockTheLog() {
        if (dsl.dialect().family() == SQLDialect.POSTGRES) {
            // jOOQ has no LOCK TABLE
            dsl.execute("LOCK TABLE " + log.table() + " IN EXCLUSIVE MODE");
        }
    }

    @FunctionalInterface
    private interface Unit {
        boolean run() throws SQLException;
    }

    /**
     * Runs {@code work} as one transaction when the connection is in autocommit: committed if it ends, rolled back if it
     * fails. Inside a transaction, just runs it.
     */
    private boolean asOneUnit(Unit work) throws SQLException {
        if (!connection.getAutoCommit()) {
            return work.run();
        }
        connection.setAutoCommit(false);
        try {
            var result = work.run();
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException failed) {
            try {
                connection.rollback();
            } catch (SQLException suppressed) {
                failed.addSuppressed(suppressed);
            }
            throw failed;
        } finally {
            connection.setAutoCommit(true);
        }
    }
}
