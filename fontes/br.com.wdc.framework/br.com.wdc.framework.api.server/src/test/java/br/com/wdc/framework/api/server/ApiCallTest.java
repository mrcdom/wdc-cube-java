package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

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
 * An implementation registered by its factory is made for each call, from the call's context, before any transaction;
 * a write runs in one unless it was registered as keeping its own.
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

    /** A write that tells how many transactions were open when it was made. */
    private final class Create implements ApiCall<ItemCreate, Long> {

        private final long openWhenMade;

        Create(ApiContext context) {
            this.openWhenMade = transactions.get();
        }

        @Override
        public Long run(ItemCreate action) {
            return this.openWhenMade;
        }
    }

    private static final class OwnCreate implements ApiCall<ItemCreate, Long> {

        OwnCreate(ApiContext context) {
            // nothing of the call to keep
        }

        @Override
        public Long run(ItemCreate action) {
            return 7L;
        }
    }

    private ApiRegistry registry() {
        return new ApiRegistry(() -> counting, token -> user())
                .register(ItemQuery.CONTRACT, Query::new)
                .register(ItemCreate.CONTRACT, Create::new)
                .requireExactly(List.of(ItemQuery.CONTRACT, ItemCreate.CONTRACT));
    }

    @Test
    public void eachCall_makesItsOwnImplementation_fromItsContext() {
        var invoker = registry().invoker();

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
    public void aWrite_runsInATransaction_openedAfterItsImplementationIsMade() {
        var answer = registry().invoker()
                .invoke(ItemCreate.CONTRACT, new ItemCreate(), user(), null);

        assertEquals("made before the transaction opened", 0L, answer.body());
        assertEquals(1, transactions.get());
    }

    @Test
    public void aWriteThatKeepsItsOwnTransactions_isSaidAtItsRegistration() {
        var answer = new ApiRegistry(() -> counting, token -> user())
                .register(ItemQuery.CONTRACT, Query::new)
                .registerOwnTransactions(ItemCreate.CONTRACT, OwnCreate::new)
                .requireExactly(List.of(ItemQuery.CONTRACT, ItemCreate.CONTRACT))
                .invoker()
                .invoke(ItemCreate.CONTRACT, new ItemCreate(), user(), null);

        assertEquals(7L, answer.body());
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
