package br.com.wdc.store.scripts.sgbd;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.sequence;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.unquotedName;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.Sequence;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the steps of each migration the database has not run yet, in order, each one once, and records each in
 * {@code EN_MIGRATION_LOG}: which migration, which step, and when (UTC).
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
 * ({@code UK_MIGRATION_LOG_STEP}), so a second record of it fails its transaction.
 * </p>
 * <p>
 * With a connection already inside a transaction (not in autocommit), the steps run in it, and the commit is the
 * caller's.
 * </p>
 * <p>
 * The log is not among the jOOQ classes of {@code persistence.impl}, which hold what the application reads: it is
 * named here, unquoted, so that each database folds the names as it folds the DDL's.
 * </p>
 */
public final class MigrationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(MigrationRunner.class);

	static final Table<Record> EN_MIGRATION_LOG = table(unquotedName("EN_MIGRATION_LOG"));
	static final Field<Long> ID = field(unquotedName("ID"), SQLDataType.BIGINT);
	static final Field<String> SCRIPT_NAME = field(unquotedName("SCRIPT_NAME"), SQLDataType.VARCHAR(255));
	static final Field<String> STEP_NAME = field(unquotedName("STEP_NAME"), SQLDataType.VARCHAR(255));
	static final Field<LocalDateTime> EXECUTED_AT = field(unquotedName("EXECUTED_AT"), SQLDataType.LOCALDATETIME);
	static final Sequence<Long> SQ_MIGRATION_LOG = sequence(unquotedName("SQ_MIGRATION_LOG"), SQLDataType.BIGINT);

	/** One step at a time in this JVM, whatever the connection. */
	private static final ReentrantLock STEP_LOCK = new ReentrantLock();

	private final Connection connection;
	private final DSLContext dsl;

	public MigrationRunner(Connection connection, DSLContext dsl) {
		this.connection = connection;
		this.dsl = dsl;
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
	Set<String> executedSteps(String scriptName) {
		return new HashSet<>(dsl.select(STEP_NAME)
				.from(EN_MIGRATION_LOG)
				.where(SCRIPT_NAME.eq(scriptName))
				.fetch(STEP_NAME));
	}

	private void record(String scriptName, String stepName) {
		dsl.insertInto(EN_MIGRATION_LOG)
				.columns(ID, SCRIPT_NAME, STEP_NAME, EXECUTED_AT)
				.values(dsl.nextval(SQ_MIGRATION_LOG), scriptName, stepName, LocalDateTime.now(ZoneOffset.UTC))
				.execute();
	}

	/** Keeps the other processes' runners out until this transaction ends (PostgreSQL; readers are not held). */
	private void lockTheLog() {
		if (dsl.dialect() == SQLDialect.POSTGRES) {
			// jOOQ has no LOCK TABLE
			dsl.execute("LOCK TABLE EN_MIGRATION_LOG IN EXCLUSIVE MODE");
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
