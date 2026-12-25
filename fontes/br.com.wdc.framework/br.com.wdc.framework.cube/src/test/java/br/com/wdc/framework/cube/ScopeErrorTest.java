package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.Map;
import java.util.function.Function;

import org.junit.Test;

/** The error a scope shows: a code other than 0 and its message, equal by value. */
public class ScopeErrorTest {

    @Test
    public void codeZero_isNoError() {
        assertThrows(IllegalArgumentException.class, () -> new ScopeError<>(0, "none"));
    }

    @Test
    public void theSameCodeAndMessage_isTheSameError_andAnotherCodeIsNot() {
        assertEquals(new ScopeError<>(3, "empty"), new ScopeError<>(3, "empty"));
        assertEquals(new ScopeError<>(3, "empty").hashCode(), new ScopeError<>(3, "empty").hashCode());
        assertNotEquals(new ScopeError<>(3, "empty"), new ScopeError<>(4, "empty"));
        assertNotEquals(new ScopeError<>(3, "empty"), new ScopeError<>(3, "missing"));
    }

    @Test
    public void fromWire_readsTheCodeAndTheMessage_andNoErrorIsNull() {
        Function<Object, String> text = String::valueOf;
        assertEquals(new ScopeError<>(2, "required"), ScopeError.fromWire(Map.of("code", 2, "message", "required"), text));
        assertEquals(new ScopeError<>(2, "required"), ScopeError.fromWire(Map.of("code", 2.0, "message", "required"), text));
        assertNull(ScopeError.fromWire(null, text));
        assertNull(ScopeError.fromWire(Map.of("message", "required"), text));
        assertNull(ScopeError.fromWire("required", text));
    }
}
