package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.ConnectException;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;

import org.junit.Test;

import br.com.wdc.framework.domain.exception.OfflineException;

/** What counts as the database out of reach, and what stays the server's mistake. */
public class DatabaseOutageTest {

    @Test
    public void anOfflineException_isAnOutage() {
        assertTrue(DatabaseOutage.isOutage(new OfflineException(new IOException("down"))));
    }

    @Test
    public void aConnectionTheDriverCouldNotGive_isAnOutage_anywhereInTheCauses() {
        assertTrue(DatabaseOutage.isOutage(new SQLTransientConnectionException("pool timed out")));
        assertTrue(DatabaseOutage.isOutage(new SQLNonTransientConnectionException("refused")));
        assertTrue("wrapped, as jOOQ does", DatabaseOutage.isOutage(new RuntimeException("query failed",
                new IllegalStateException(new SQLTransientConnectionException("pool timed out")))));
    }

    @Test
    public void aConnectionState_isAnOutage_butForAProtocolViolation() {
        assertTrue(DatabaseOutage.isOutage(new SQLException("connection lost", "08006")));
        assertTrue(DatabaseOutage.isOutage(new SQLException("cannot connect", "08001")));
        assertFalse("a client's mistake can cause it", DatabaseOutage.isOutage(new SQLException("protocol", "08P01")));
    }

    @Test
    public void aServerShuttingDown_isAnOutage() {
        assertTrue(DatabaseOutage.isOutage(new SQLException("admin shutdown", "57P01")));
        assertTrue(DatabaseOutage.isOutage(new SQLException("crash shutdown", "57P02")));
        assertTrue(DatabaseOutage.isOutage(new SQLException("cannot connect now", "57P03")));
        assertFalse("a query canceled is not", DatabaseOutage.isOutage(new SQLException("canceled", "57014")));
    }

    @Test
    public void theChainOfAnSqlException_isRead() {
        var batch = new SQLException("batch failed", "42000");
        batch.setNextException(new SQLException("connection lost", "08006"));
        assertTrue(DatabaseOutage.isOutage(new RuntimeException(batch)));
    }

    @Test
    public void aMistake_isNoOutage() {
        assertFalse(DatabaseOutage.isOutage(new SQLException("syntax error", "42601")));
        assertFalse(DatabaseOutage.isOutage(new SQLException("no state")));
        assertFalse(DatabaseOutage.isOutage(new IllegalStateException("boom")));
    }

    @Test
    public void aSocketRefusedOutsideTheDriver_isNoOutage() {
        assertFalse("a call to another service", DatabaseOutage.isOutage(new RuntimeException(
                new ConnectException("Connection refused"))));
    }

    @Test
    public void aCycleOfCauses_ends() {
        var first = new RuntimeException("first");
        var second = new RuntimeException("second", first);
        first.initCause(second);
        assertFalse(DatabaseOutage.isOutage(first));
    }

}
