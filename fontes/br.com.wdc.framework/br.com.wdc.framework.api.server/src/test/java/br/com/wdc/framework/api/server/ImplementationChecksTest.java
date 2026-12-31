package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import br.com.wdc.framework.api.server.sample.ItemCreate;
import br.com.wdc.framework.api.server.sample.ItemDelete;
import br.com.wdc.framework.api.server.sample.ItemQuery;

/**
 * The guard over every implementation of a registry: made with no user, with a user who holds no role and with one who
 * holds every role, none touches the database; refusing is allowed, failing otherwise is not.
 */
public class ImplementationChecksTest {

    private static final Set<String> ROLES = Set.of("ADMIN", "CUSTOMER");

    private final AtomicLong uses = new AtomicLong();

    private ApiRegistry registry() {
        return new ApiRegistry(() -> null, token -> null);
    }

    @Test
    public void implementationsThatRefuseOrReadOnlyTheContext_pass() {
        var registry = registry()
                .register(ItemCreate.CONTRACT, context -> {
                    context.requireRole(Set.of("ADMIN"));
                    return action -> 1L;
                })
                .register(ItemQuery.CONTRACT, context -> action -> null);

        assertEquals(List.of(), ImplementationChecks.madeWithTheDatabase(registry, ROLES, uses::get));
        ImplementationChecks.assertMadeWithoutTheDatabase(registry, ROLES, uses::get);
    }

    @Test
    public void oneThatReadsInItsConstructor_isNamed_forEachContext() {
        var registry = registry()
                .register(ItemQuery.CONTRACT, context -> {
                    uses.incrementAndGet(); // a read the constructor should leave to run
                    return action -> null;
                });

        var problems = ImplementationChecks.madeWithTheDatabase(registry, ROLES, uses::get);

        assertEquals(3, problems.size());
        assertTrue(problems.get(0), problems.get(0).endsWith(", made with no user, touched the database: a constructor "
                + "reads only its context, and the reads are run's"));
        assertTrue(problems.get(1), problems.get(1).contains(", made with a user with no roles, touched the database"));
        var failure = assertThrows(AssertionError.class,
                () -> ImplementationChecks.assertMadeWithoutTheDatabase(registry, ROLES, uses::get));
        assertEquals(String.join("\n", problems), failure.getMessage());
    }

    @Test
    public void aReadPastTheRoleCheck_isReached_byTheUserWithEveryRole() {
        var registry = registry()
                .register(ItemCreate.CONTRACT, context -> {
                    context.requireRole(Set.of("ADMIN"));
                    uses.incrementAndGet(); // a read past the check
                    return action -> 1L;
                });

        var problems = ImplementationChecks.madeWithTheDatabase(registry, ROLES, uses::get);

        assertEquals(1, problems.size());
        assertTrue(problems.get(0), problems.get(0).contains(", made with a user with every role, touched the database"));
    }

    @Test
    public void oneThatFailsOtherwiseThanByRefusing_isNamed() {
        var registry = registry()
                .register(ItemDelete.CONTRACT, context -> {
                    throw new IllegalStateException("no shelf");
                });

        var problems = ImplementationChecks.madeWithTheDatabase(registry, ROLES, uses::get);

        assertEquals(3, problems.size());
        assertTrue(problems.get(0), problems.get(0).endsWith(", made with no user, failed: "
                + "java.lang.IllegalStateException: no shelf"));
    }
}
