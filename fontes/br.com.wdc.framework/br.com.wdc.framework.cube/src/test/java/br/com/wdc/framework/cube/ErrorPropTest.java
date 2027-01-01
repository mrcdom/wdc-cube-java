package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.function.Function;

import org.junit.Test;

/** The error a scope shows: its code and its message set together, none being {@code null}. */
public class ErrorPropTest {

    static class FormScope extends Scope {
        public final ErrorProp<String> error = errorProp("error");
    }

    static class FormPresenter extends AbstractCubePresenter<CubePlaceTest.TestApp, FormScope> {

        int updates;

        FormPresenter() {
            super(new CubePlaceTest.TestApp(), new FormScope());
            scope.setUpdater(() -> updates++);
        }
    }

    @Test
    public void startsWithNoError() {
        var scope = new FormScope();
        assertNull(scope.error.get());
        assertFalse(scope.error.isSet());
        assertEquals(0, scope.error.code());
        assertNull(scope.error.message());
    }

    @Test
    public void setsTheCodeAndTheMessageTogether() {
        var p = new FormPresenter();

        p.scope.error.set(3, "not found");

        assertTrue(p.scope.error.isSet());
        assertEquals(new ScopeError<>(3, "not found"), p.scope.error.get());
        assertEquals(3, p.scope.error.code());
        assertEquals("not found", p.scope.error.message());
        assertEquals(1, p.updates);
    }

    @Test
    public void theSameErrorAsksForNothing_andAClearAsksOnce() {
        var p = new FormPresenter();
        p.scope.error.set(3, "not found");

        p.scope.error.set(3, "not found");
        assertEquals(1, p.updates);

        p.scope.error.clear();
        p.scope.error.clear();
        assertFalse(p.scope.error.isSet());
        assertEquals(2, p.updates);
    }

    @Test
    public void readsTheErrorAClientGot() {
        assertEquals(new ScopeError<>(2, "M:x"),
                ScopeError.fromWire(Map.of("code", 2L, "message", "x"), m -> "M:" + m));
        Function<Object, String> any = String::valueOf;
        assertNull(ScopeError.fromWire(null, any));
        assertNull("no code, no error", ScopeError.fromWire(Map.of("message", "x"), any));
    }
}
