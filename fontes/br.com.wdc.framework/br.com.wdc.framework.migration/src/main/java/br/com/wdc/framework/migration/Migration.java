package br.com.wdc.framework.migration;

import java.sql.SQLException;
import java.util.List;

/**
 * A migration: the steps that bring a database made before it to the schema the application makes now. Each step
 * runs once, in order, and is recorded in the log ({@link MigrationLog}) under the migration's name and its own
 * ({@link MigrationRunner}).
 *
 * <p>
 * A step finds out whether there is anything for it to do: it also runs on a database the application has just made,
 * where it changes nothing, and on one made before the log, which already has some of what it brings.
 * </p>
 */
public interface Migration {

    /** The name its steps are recorded under: the class's. */
    default String name() {
        return getClass().getSimpleName();
    }

    /** The steps, in the order they run. */
    List<Step> steps();

    /** A step: the name it is recorded under, and what it does. */
    record Step(String name, Work work) {
    }

    /** What a step does, on the connection of the migration. */
    @FunctionalInterface
    interface Work {
        void run() throws SQLException;
    }

    static Step step(String name, Work work) {
        return new Step(name, work);
    }
}
