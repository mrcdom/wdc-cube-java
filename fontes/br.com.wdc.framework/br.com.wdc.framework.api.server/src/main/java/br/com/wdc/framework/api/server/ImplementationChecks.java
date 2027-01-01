package br.com.wdc.framework.api.server;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * What a test checks of every implementation a registry holds, at once: that making it touches no database. The
 * invoker makes an implementation before it opens the call's transaction, so the constructor decides who may, reading
 * only the context, and reads nothing (ADR 0163). Each implementation is made in the contexts the invoker makes for
 * it: one of a public action with no user; any other with a user who holds no role, and with a user who holds every
 * role of the application, which goes past each check to the end of the constructor. It may refuse (an
 * {@link ApiException}) or be made, and each time {@code databaseUses} must not move. The registry must have started
 * ({@link ApiRegistry#requireExactly}), so every implementation the application declares is checked.
 *
 * <pre>
 * ImplementationChecks.assertMadeWithoutTheDatabase(registry, Role.names(EnumSet.allOf(Role.class)),
 *         () -&gt; transactions.transactionsBegun() + connections.connectionsAcquired());
 * </pre>
 *
 * {@code databaseUses} counts what reaches the database: the transactions begun
 * ({@code TransactionServiceImpl.transactionsBegun()}) and the connections statements asked for
 * ({@code TransactionAwareConnectionProvider.connectionsAcquired()}).
 */
public final class ImplementationChecks {

    /** A user the application does not know, who holds {@code roles}. */
    private record Holding(Set<String> roles) implements SecurityContext {

        @Override
        public Long userId() {
            return Long.MAX_VALUE;
        }

        @Override
        public String userName() {
            return roles.isEmpty() ? "a-user-with-no-roles" : "a-user-with-every-role";
        }
    }

    private ImplementationChecks() {
    }

    /**
     * The implementations of {@code registry} that touched the database, or failed otherwise than by refusing, when
     * made as the invoker makes them: a public action's with no user, any other's with a user who holds no role and
     * with one who holds {@code everyRole}, the application's roles. One line each, naming the action and the context.
     *
     * @throws IllegalStateException when the registry has not started
     */
    public static List<String> madeWithTheDatabase(ApiRegistry registry, Collection<String> everyRole,
            LongSupplier databaseUses) {
        var withNoRoles = new Holding(Set.of());
        var withEveryRole = new Holding(Set.copyOf(everyRole));
        var out = new ArrayList<String>();
        for (var entry : registry.registered().entrySet()) {
            var action = entry.getKey().actionName();
            var factory = entry.getValue().factory();
            if (entry.getKey().isPublic()) {
                // the invoker makes a public action's implementation with no user, whoever calls
                check(out, action, "no user", () -> factory.apply(new ApiContext(null, "127.0.0.1")), databaseUses);
                continue;
            }
            // and any other only for a user: one with no user is refused before
            check(out, action, "a user with no roles", () -> factory.apply(new ApiContext(withNoRoles, "127.0.0.1")),
                    databaseUses);
            check(out, action, "a user with every role", () -> factory.apply(new ApiContext(withEveryRole,
                    "127.0.0.1")), databaseUses);
        }
        return out;
    }

    /** Fails, naming each, unless no implementation of {@code registry} touches the database when it is made. */
    public static void assertMadeWithoutTheDatabase(ApiRegistry registry, Collection<String> everyRole,
            LongSupplier databaseUses) {
        var problems = madeWithTheDatabase(registry, everyRole, databaseUses);
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("\n", problems));
        }
    }

    private static void check(List<String> out, String action, String who, Runnable make, LongSupplier databaseUses) {
        var before = databaseUses.getAsLong();
        try {
            make.run();
        } catch (ApiException refused) {
            // refusing who asks is what the constructor is for
        } catch (OutOfMemoryError e) {
            // the JVM's, not the implementation's
            throw e;
        } catch (Throwable e) {
            // an Error too (an assert, a class that cannot load): named with its action, as any other failure
            out.add(action + ", made with " + who + ", failed: " + e);
            return;
        }
        if (databaseUses.getAsLong() != before) {
            out.add(action + ", made with " + who + ", touched the database: a constructor reads only its context, "
                    + "and the reads are run's");
        }
    }
}
