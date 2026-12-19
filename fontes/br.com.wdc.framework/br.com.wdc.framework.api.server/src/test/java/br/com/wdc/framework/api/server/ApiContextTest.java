package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.security.PrivateKey;
import java.util.Set;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.domain.security.SecurityContext;

public class ApiContextTest {

    @Test
    public void aUserWithOneOfTheRolesIsLetThrough() {
        var manager = user(Set.of("CUSTOMER", "MANAGER"));
        var context = new ApiContext(manager, ApiSession.ANONYMOUS, "127.0.0.1");

        assertSame(manager, context.requireRole(Set.of("ADMIN", "MANAGER")));
    }

    @Test
    public void aUserWithNoneOfTheRolesIsForbidden() {
        var context = new ApiContext(user(Set.of("CUSTOMER")), ApiSession.ANONYMOUS, "127.0.0.1");

        assertFails(Api.Error.FORBIDDEN, () -> context.requireRole(Set.of("ADMIN", "MANAGER")));
    }

    @Test
    public void aUserWithNoRolesIsForbidden() {
        var context = new ApiContext(user(null), ApiSession.ANONYMOUS, "127.0.0.1");

        assertFails(Api.Error.FORBIDDEN, () -> context.requireRole(Set.of("ADMIN")));
    }

    @Test
    public void noUserIsAnExpiredSessionNotAForbiddenOne() {
        var context = new ApiContext(null, ApiSession.ANONYMOUS, "127.0.0.1");

        assertFails(Api.Error.SESSION_EXPIRED, () -> context.requireRole(Set.of("ADMIN")));
    }

    private static void assertFails(Api.Error expected, Runnable call) {
        try {
            call.run();
            fail("expected " + expected);
        } catch (ApiException failure) {
            assertTrue(failure.code(), failure.is(expected));
        }
    }

    private static SecurityContext user(Set<String> roles) {
        return new SecurityContext() {
            @Override
            public Long userId() {
                return 1L;
            }

            @Override
            public String userName() {
                return "someone";
            }

            @Override
            public Set<String> roles() {
                return roles;
            }

            @Override
            public PrivateKey privateKey() {
                return null;
            }

            @Override
            public String publicKeyBase64() {
                return null;
            }
        };
    }

}
