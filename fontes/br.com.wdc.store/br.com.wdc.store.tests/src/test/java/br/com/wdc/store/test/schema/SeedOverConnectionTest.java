package br.com.wdc.store.test.schema;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.SQLException;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.scheme.Tables;
import br.com.wdc.store.scripts.sgbd.DBCreate;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The seed writes into the database {@code DBCreate} was given, through the repositories' rules, and leaves the one the
 * module is bound to as it was.
 */
public class SeedOverConnectionTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    @Test
    public void aDatabaseOfItsOwn_isSeeded_andTheModulesStaysAsItWas() throws SQLException {
        var module = StoreDSLContext.BEAN.get();
        module.update(Tables.EN_USER)
                .set(Tables.EN_USER.NAME, "Changed in the module's database")
                .where(Tables.EN_USER.ID.eq(DBReset.JOHN_DOE_ID))
                .execute();

        try (var connection = DriverManager.getConnection("jdbc:h2:mem:seed-over-connection;DB_CLOSE_DELAY=-1", "sa",
                "sa")) {
            new DBCreate()
                    .withConnection(connection)
                    .withReset()
                    .run();

            try (var st = connection.createStatement()) {
                var users = st.executeQuery("SELECT USERNAME FROM EN_USER ORDER BY ID");
                var logins = new StringBuilder();
                while (users.next()) {
                    logins.append(users.getString(1))
                            .append(' ');
                }
                assertEquals("admin jdoe jroe ", logins.toString());

                var paid = st.executeQuery("SELECT PRICE FROM EN_PURCHASEITEM WHERE ID = "
                        + DBReset.ADMIN_FIRST_PURCHASE_ITEM0_ID);
                paid.next();
                assertEquals("the price paid back then, not the product's", 0,
                        new BigDecimal("200").compareTo(paid.getBigDecimal(1)));
            }
            try (var st = connection.createStatement()) {
                st.execute("DROP ALL OBJECTS");
            }
        }

        assertEquals("Changed in the module's database", module.select(Tables.EN_USER.NAME)
                .from(Tables.EN_USER)
                .where(Tables.EN_USER.ID.eq(DBReset.JOHN_DOE_ID))
                .fetchOne(Tables.EN_USER.NAME));
    }
}
