package br.com.wdc.cube.backend.supports;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.store.domain.StoreConfig;
import io.agroal.api.AgroalDataSource;

/** How the host sets its connection pool up. No database server is needed: the pool starts empty. */
public class SqlDataSourceSupportTest {

    @Rule
    public TemporaryFolder workDir = new TemporaryFolder();

    private final Defer cleanUp = new Defer();

    @After
    public void closePool() {
        cleanUp.run();
    }

    /** A connection PostgreSQL's driver lost is discarded when it is given back, not lent again. */
    @Test
    public void onPostgres_aLostConnectionIsFatal_aRefusedStatementIsNot() throws Exception {
        var sorter = pool("jdbc:postgresql://127.0.0.1:1/none")
                .getConfiguration()
                .connectionPoolConfiguration()
                .exceptionSorter();

        assertTrue("an I/O error", sorter.isFatal(new SQLException("An I/O error occurred", "08006")));
        assertTrue("a closed connection", sorter.isFatal(new SQLException("This connection has been closed", "08003")));
        assertFalse("a duplicate key", sorter.isFatal(new SQLException("duplicate key value", "23505")));
    }

    /** Whoever keeps a connection is named in the log, while it is still kept. */
    @Test
    public void aConnectionNotGivenBack_isReportedInTheLog() throws Exception {
        var dataSource = pool("jdbc:h2:mem:pool-leak", "pool.leakTimeoutSeconds = 1");
        var log = new ByteArrayOutputStream();
        var err = System.err;
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
        try (var _ = dataSource.getConnection()) {
            var until = System.currentTimeMillis() + 10_000;
            while (!log.toString(StandardCharsets.UTF_8).contains("possibly leaked")
                    && System.currentTimeMillis() < until) {
                Thread.sleep(50);
            }
        } finally {
            System.setErr(err);
        }
        var logged = log.toString(StandardCharsets.UTF_8);
        assertTrue("logged: " + logged, logged.contains("possibly leaked; borrowed by " + Thread.currentThread()));
    }

    private AgroalDataSource pool(String url, String... settings) throws Exception {
        Files.writeString(workDir.newFolder("config").toPath().resolve("application.toml"), """
                [database]
                url = "%s"
                pool.minIdle = 0
                %s
                """.formatted(url, String.join("\n", settings)));
        var config = StoreConfig.Internals.load(workDir.getRoot().toPath());
        return new SqlDataSourceSupport("", config).init(cleanUp).unwrap(AgroalDataSource.class);
    }
}
