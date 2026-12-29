package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.Test;

import br.com.wdc.framework.api.server.sample.Item;
import br.com.wdc.framework.api.server.sample.ItemCreate;
import br.com.wdc.framework.api.server.sample.ItemQuery;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * An implementation registered by its factory is made for each call, from the call's context, and what it is decides
 * whether a write runs in a transaction, as for one registered by an instance.
 */
public class ApiCallTest {

    private final AtomicInteger transactions = new AtomicInteger();

    /** A transaction service that only counts the transactions it opens, and runs the work. */
    @SuppressWarnings("unchecked")
    private final TransactionService counting = (TransactionService) Proxy.newProxyInstance(
            TransactionService.class.getClassLoader(), new Class<?>[] { TransactionService.class },
            (proxy, method, args) -> {
                if (!method.getName()
                        .equals("requiredCall")) {
                    throw new UnsupportedOperationException(method.getName());
                }
                transactions.incrementAndGet();
                return ((Function<TransactionContext, Object>) args[0]).apply(null);
            });

    private final List<ApiContext> made = new ArrayList<>();

    /** Keeps its call's context in a field, and reads it in run. */
    private final class Query implements ApiCall<ItemQuery, Item> {

        private final ApiContext context;

        Query(ApiContext context) {
            this.context = context;
            made.add(context);
        }

        @Override
        public Item run(ItemQuery action) {
            return new Item(action.itemId(), this.context.requireUser()
                    .userName(), null);
        }
    }

    private static final class OwnCreate implements ApiCall<ItemCreate, Long>, ApiImpl.OwnTransactions {

        OwnCreate(ApiContext context) {
            // nothing of the call to keep
        }

        @Override
        public Long run(ItemCreate action) {
            return 7L;
        }
    }

    private ApiRegistry registry(Function<ApiContext, ? extends ApiCall<ItemCreate, Long>> create) {
        return new ApiRegistry(() -> counting, token -> user())
                .register(ItemQuery.CONTRACT, Query::new)
                .register(ItemCreate.CONTRACT, create)
                .requireExactly(List.of(ItemQuery.CONTRACT, ItemCreate.CONTRACT));
    }

    @Test
    public void eachCall_makesItsOwnImplementation_fromItsContext() {
        var invoker = registry(context -> action -> 1L).invoker();

        var first = invoker.invoke(ItemQuery.CONTRACT, new ItemQuery()
                .withItemId(3L), user(), null);
        var second = invoker.invoke(ItemQuery.CONTRACT, new ItemQuery()
                .withItemId(4L), user(), null);

        assertEquals(2, made.size());
        assertNotSame(made.get(0), made.get(1));
        assertEquals(new Item(3L, "jdoe", null), first.body());
        assertEquals(new Item(4L, "jdoe", null), second.body());
        assertEquals("a query opens no transaction", 0, transactions.get());
    }

    @Test
    public void aWrite_runsInATransaction() {
        var answer = registry(context -> action -> 1L).invoker()
                .invoke(ItemCreate.CONTRACT, new ItemCreate(), user(), null);

        assertEquals(1L, answer.body());
        assertEquals(1, transactions.get());
    }

    @Test
    public void aWriteThatKeepsItsOwnTransactions_isKnownByWhatTheFactoryMade() {
        var answer = registry(OwnCreate::new).invoker()
                .invoke(ItemCreate.CONTRACT, new ItemCreate(), user(), null);

        assertEquals(7L, answer.body());
        assertEquals(0, transactions.get());
    }

    @Test
    public void anInstanceThatKeepsItsOwnTransactions_isStillKnownAsOne() {
        final class Shared implements ApiImpl<ItemCreate, Long>, ApiImpl.OwnTransactions {
            @Override
            public Long run(ItemCreate action, ApiContext context) {
                return 9L;
            }
        }
        var shared = new Shared();
        var invoker = new ApiRegistry(() -> counting, token -> user())
                .register(ItemCreate.CONTRACT, shared)
                .requireExactly(List.of(ItemCreate.CONTRACT))
                .invoker();

        assertSame(9L, invoker.invoke(ItemCreate.CONTRACT, new ItemCreate(), user(), null)
                .body());
        assertEquals(0, transactions.get());
    }

    private static SecurityContext user() {
        return new SecurityContext() {
            @Override
            public Long userId() {
                return 1L;
            }

            @Override
            public String userName() {
                return "jdoe";
            }

            @Override
            public Set<String> roles() {
                return Set.of("CUSTOMER");
            }
        };
    }
}
