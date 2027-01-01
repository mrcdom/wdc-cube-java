package br.com.wdc.store.test.schema;

import static org.junit.Assert.assertEquals;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jooq.Table;
import org.junit.ClassRule;
import org.junit.Test;

import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * What a reset does with each table is decided, not forgotten: a table added later goes in the list of those it empties
 * or in the list of those it keeps.
 */
public class DatabaseResetTablesTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    /** Read from the database, not from the generated classes: those leave the migration log out. */
    private static Set<String> tablesOfTheSchema() {
        return StoreDSLContext.BEAN.get()
                .connectionResult(connection -> {
                    var tables = new HashSet<String>();
                    // only the current schema counts: the same database may hold the tables in another one too
                    try (var rs = connection.getMetaData()
                            .getTables(null, connection.getSchema(), "%", new String[] { "TABLE", "BASE TABLE" })) {
                        while (rs.next()) {
                            tables.add(rs.getString("TABLE_NAME")
                                    .toUpperCase());
                        }
                    }
                    return tables;
                });
    }

    @Test
    public void everyTableOfTheSchema_isEitherEmptiedByAReset_orKeptOnPurpose() {
        var cleared = DBReset.CLEARED_TABLES.stream()
                .map(Table::getName)
                .map(String::toUpperCase)
                .toList();
        var decided = Stream.concat(cleared.stream(), DBReset.KEPT_TABLES.stream())
                .toList();
        assertEquals("a table is in one list only", decided.size(), Set.copyOf(decided)
                .size());
        assertEquals(tablesOfTheSchema(), decided.stream()
                .collect(Collectors.toSet()));
    }
}
