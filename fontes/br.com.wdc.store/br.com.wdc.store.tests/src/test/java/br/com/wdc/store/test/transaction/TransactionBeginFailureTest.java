package br.com.wdc.store.test.transaction;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.time.Duration;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.persistence.transaction.TransactionScope;

import io.agroal.api.AgroalDataSource;
import io.agroal.api.configuration.supplier.AgroalDataSourceConfigurationSupplier;

/**
 * A transaction that cannot start, in JDBC mode: the connection it took goes back to the pool, whatever kind of failure
 * it was, and the next transaction gets it (the pool here has only one).
 */
public class TransactionBeginFailureTest {

    private AgroalDataSource pool;

    @Before
    public void openPool() throws Exception {
        pool = AgroalDataSource.from(new AgroalDataSourceConfigurationSupplier()
                .metricsEnabled(true)
                .connectionPoolConfiguration(cp -> cp
                        .maxSize(1)
                        .acquisitionTimeout(Duration.ofSeconds(1))
                        .connectionFactoryConfiguration(cf -> cf
                                .jdbcUrl("jdbc:h2:mem:begin-failure")
                                .connectionProviderClassName("org.h2.jdbcx.JdbcDataSource"))));
    }

    @After
    public void closePool() {
        pool.close();
    }

    @Test
    public void aRuntimeException_givesTheConnectionBack() throws Exception {
        assertGivenBackAfter(new IllegalStateException("not a SQLException"));
    }

    @Test
    public void anError_givesTheConnectionBack() throws Exception {
        assertGivenBackAfter(new NoClassDefFoundError("a class of the driver"));
    }

    private void assertGivenBackAfter(Throwable failure) throws Exception {
        try {
            TransactionScope.begin(whoseConnectionsFailWith(failure));
            fail("the transaction should not have started");
        } catch (RuntimeException | Error thrown) {
            assertSame(failure, thrown);
        }
        assertFalse(TransactionScope.isActive());
        assertEquals("connections still borrowed", 0, pool.getMetrics().activeCount());
        TransactionScope.begin(pool).close();
    }

    /** The pool, with connections that refuse to leave autocommit. */
    private DataSource whoseConnectionsFailWith(Throwable failure) {
        return proxy(DataSource.class, pool, (method, result) -> {
            if (!method.equals("getConnection")) {
                return result;
            }
            return proxy(Connection.class, result, (called, returned) -> {
                if (called.equals("getAutoCommit")) {
                    throw failure;
                }
                return returned;
            });
        });
    }

    private interface Answer {
        Object of(String method, Object result) throws Throwable;
    }

    private static <T> T proxy(Class<T> type, Object target, Answer answer) {
        InvocationHandler handler = (self, method, args) -> {
            try {
                return answer.of(method.getName(), method.invoke(target, args));
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
    }
}
