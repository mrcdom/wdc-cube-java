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

    /**
     * An action whose implementation reports how far it got while it runs: a value of type {@code P}, which its
     * contract declares ({@code reports(codec, type, doc)}). The implementation reports through
     * {@code context.progress(action)}; a caller that wants the reports runs it with
     * {@link ActionRunner#run(Reporting, br.com.wdc.framework.commons.concurrent.ProgressSink)}: in the server's
     * process they come as the implementation gives them, over REST as a task the runner follows. Run with
     * {@link ActionRunner#run(ApiAction)}, it answers as any action does, and its reports go nowhere.
     *
     * @param <O> the action's {@code Outcome}
     * @param <P> what the implementation reports
     */
    interface Reporting<O, P> extends ApiAction<O> {
    }

}
