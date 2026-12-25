package br.com.wdc.framework.jooq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;

import org.jooq.ExecuteContext;
import org.junit.Test;

import br.com.wdc.framework.domain.exception.ConstraintViolationException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;

/** What the database refuses as the request's fault becomes the domain's error, saying what it was. */
public class DataGuardListenerTest {

    /** The error the listener puts in place of the database's, for a failure of that SQL state. */
    private static RuntimeException refused(String state) {
        var put = new AtomicReference<RuntimeException>();
        var sql = new SQLException("refused", state);
        var ctx = (ExecuteContext) Proxy.newProxyInstance(ExecuteContext.class.getClassLoader(),
                new Class<?>[] { ExecuteContext.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "sqlException" -> sql;
                    case "exception" -> {
                        if (args != null && args.length == 1) {
                            put.set((RuntimeException) args[0]);
                        }
                        yield null;
                    }
                    default -> null;
                });
        new DataGuardListener().exception(ctx);
        return put.get();
    }

    @Test
    public void aPatternWithAnEscapeThatEscapesNothing_isAnInvalidRequest() {
        var error = refused("22025");
        assertTrue(error instanceof InvalidRequestException);
        assertEquals("A search pattern ends with an escape that escapes nothing", error.getMessage());
    }

    @Test
    public void eachStateTheRequestCauses_saysWhatItWas() {
        assertEquals("A text is longer than its field holds", refused("22001").getMessage());
        assertEquals("A number is out of the range its field holds", refused("22003").getMessage());
        assertEquals("A text has a character the database does not store", refused("22021").getMessage());
        assertTrue(refused("23505") instanceof ConstraintViolationException);
        assertEquals("A required field has no value", refused("23502").getMessage());
        assertEquals("A reference to a row that does not exist, or a row that is still referenced",
                refused("23503").getMessage());
        assertEquals("A value that is already taken", refused("23505").getMessage());
        assertEquals("The data refuses the change", refused("23514").getMessage());
    }

    @Test
    public void aFailureOfAnotherKind_isLeftAsItIs() {
        assertNull(refused("08006"));
        assertNull(refused(null));
    }
}
