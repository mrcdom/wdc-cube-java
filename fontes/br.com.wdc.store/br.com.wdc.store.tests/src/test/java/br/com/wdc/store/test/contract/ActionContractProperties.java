package br.com.wdc.store.test.contract;

import java.util.Objects;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.server.LocalActionRunner;
import br.com.wdc.store.api.product.ProductImageQuery;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductPricesQuery;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.store.api.session.SessionQuery;
import br.com.wdc.store.presentation.StoreSession;
import br.com.wdc.store.test.util.TestEnvironment;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;

/**
 * An action answers the same in the server's process as over the network: the same body, or the same failure. The
 * process runs it through the codecs ({@link LocalActionRunner} with {@code throughCodecs}), so what the contract does
 * not carry over the wire is not carried in the process either.
 */
class ActionContractProperties {

    private static TestEnvironment env;
    private static StoreSession session;
    private static ActionRunner rest;
    private static ActionRunner local;

    @BeforeContainer
    static void start() {
        env = new TestEnvironment(TestEnvironment.Mode.REST);
        env.start();
        env.resetDatabase();
        session = new StoreSession(env::restActions);
        session.signIn("jdoe", "jdoe");
        rest = env.restActions(session);
        local = new LocalActionRunner(env.registry()
                .invoker(), session, true);
    }

    @AfterContainer
    static void stop() {
        session.close();
        env.stop();
    }

    /** What an action gave back: its body (the outcome without its timing), or its failure's code. */
    private record Result(Object body, String failure) {

        @Override
        public boolean equals(Object other) {
            return other instanceof Result that && Objects.deepEquals(body, that.body)
                    && Objects.equals(failure, that.failure);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(failure);
        }
    }

    private static Result resultOf(ActionRunner runner, ApiAction<?> action) {
        try {
            return new Result(bodyOf(runner.run(action)), null);
        } catch (ApiException failure) {
            return new Result(null, failure.code());
        }
    }

    private static Object bodyOf(Object outcome) {
        if (outcome == null || !outcome.getClass().isRecord()) {
            return outcome;
        }
        for (var component : outcome.getClass().getRecordComponents()) {
            if (component.getType() != ApiTiming.class) {
                try {
                    return component.getAccessor().invoke(outcome);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return null;
    }

    @Property(tries = 300)
    void anActionAnswersTheSame_inTheProcessAndOverTheNetwork(@ForAll("actions") ApiAction<?> action) {
        var overTheNetwork = resultOf(rest, action);
        var inTheProcess = resultOf(local, action);
        if (!overTheNetwork.equals(inTheProcess)) {
            throw new AssertionError(action.contract() + " " + describe(action) + "\n  over the network: "
                    + overTheNetwork + "\n  in the process:   " + inTheProcess);
        }
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static String describe(ApiAction<?> action) {
        var contract = (ActionContract) action.contract();
        var request = contract.requestOf(action);
        return request.uri(contract.route()) + (request.bodyJson() == null ? "" : " " + request.bodyJson());
    }

    @Provide
    Arbitrary<ApiAction<?>> actions() {
        var ids = Arbitraries.oneOf(Arbitraries.longs()
                .between(-2, 12), Arbitraries.longs());
        var sizes = Arbitraries.oneOf(Arbitraries.integers()
                .between(-2, 12), Arbitraries.integers())
                .injectNull(0.1);
        var prices = Arbitraries.oneOf(Arbitraries.doubles()
                .between(-10, 2_000_000), Arbitraries.of(Double.NaN, Double.POSITIVE_INFINITY, 0.0, 16.0))
                .injectNull(0.1);
        return Arbitraries.<ApiAction<?>> oneOf(
                ids.map(id -> new ProductQuery()
                        .withProductId(id)),
                ids.map(id -> new ProductImageQuery()
                        .withProductId(id)),
                sizes.map(limit -> new ProductListQuery()
                        .withLimit(limit)),
                ids.list()
                        .ofMaxSize(6)
                        .map(list -> new ProductPricesQuery()
                                .withProductId(list)),
                sizes.flatMap(page -> sizes.map(pageSize -> new PurchasesPageQuery()
                        .withPage(page)
                        .withPageSize(pageSize))),
                ids.map(id -> new ReceiptQuery()
                        .withPurchaseId(id)),
                Arbitraries.just(new SessionQuery()),
                // the signed-in user is a customer: refused, whatever the price
                ids.flatMap(id -> prices.map(price -> new ProductPriceUpdate()
                        .withProductId(id)
                        .withPrice(price))));
    }
}
