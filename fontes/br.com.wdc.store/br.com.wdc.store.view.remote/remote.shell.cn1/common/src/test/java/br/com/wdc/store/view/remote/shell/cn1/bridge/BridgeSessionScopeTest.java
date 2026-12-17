package br.com.wdc.store.view.remote.shell.cn1.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The scopes the host sends ({@link BridgeSession#applyScope}), parsed as they arrive ({@link BridgeSession#parse}): a
 * scope marked {@code "~": true} is merged into the one kept — a {@code null} removes the field, a field it does not
 * carry stays —, and any other replaces it whole.
 */
class BridgeSessionScopeTest {

    private final Map<String, Map<String, Object>> scopes = new HashMap<>();

    private String apply(String json) {
        return BridgeSession.applyScope(scopes, BridgeSession.parse(json));
    }

    @Test
    void aPatchIsMergedIntoTheScopeKept() {
        apply("{\"#\":\"c8a1f0e2b7d4:5\",\"name\":\"Product A\",\"quantity\":2,\"note\":\"gift\"}");

        assertEquals("c8a1f0e2b7d4:5", apply("{\"#\":\"c8a1f0e2b7d4:5\",\"~\":true,\"quantity\":3,\"note\":null}"));

        Map<String, Object> scope = scopes.get("c8a1f0e2b7d4:5");
        assertEquals("Product A", scope.get("name"));
        assertEquals(3, ((Number) scope.get("quantity")).intValue());
        assertFalse(scope.containsKey("note"));
        assertFalse(scope.containsKey("~"));
    }

    @Test
    void aWholeScopeReplacesTheOneKept() {
        apply("{\"#\":\"c8a1f0e2b7d4:5\",\"name\":\"Product A\",\"quantity\":2}");

        apply("{\"#\":\"c8a1f0e2b7d4:5\",\"name\":\"Product B\"}");

        Map<String, Object> scope = scopes.get("c8a1f0e2b7d4:5");
        assertEquals("Product B", scope.get("name"));
        assertFalse(scope.containsKey("quantity"));
    }

    @Test
    void anObjectWithNoViewIdIsLeftOut() {
        assertNull(apply("{\"name\":\"Product A\"}"));
        assertEquals(0, scopes.size());
    }
}
