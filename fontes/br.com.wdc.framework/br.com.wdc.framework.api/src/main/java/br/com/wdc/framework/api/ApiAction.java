package br.com.wdc.framework.api;

/**
 * Something a presenter asks of the server: an instance of a class of the API's contract, with the request as its
 * fields, whose {@link #contract()} says how it goes over REST. It runs in the server's process when the server runs
 * it, and over REST otherwise; the presenter does not know which ({@link ActionRunner}).
 *
 * <pre>
 * public final class ProductQuery implements ApiAction&lt;ProductQuery.Outcome&gt; {
 *     public static final Contract CONTRACT = new Contract();
 *     public record Outcome(ProductItem product, ApiTiming timing) {}
 *     private final Long productId;
 *     ...
 *     public static final class Contract extends ActionContract&lt;ProductQuery, ProductItem, Outcome&gt; { ... }
 * }
 *
 * var product = app.actions()
 *         .run(new ProductQuery()
 *                 .withProductId(id))
 *         .product();
 * </pre>
 *
 * An action is immutable: each {@code withXxx(...)} answers a copy with that value.
 *
 * @param <O> what {@link ActionRunner#run} answers: the action's {@code Outcome}, its body and timing
 */
public interface ApiAction<O> {

    /** How the action goes over REST: the {@code CONTRACT} of its class. */
    ActionContract<?, ?, O> contract();

}
