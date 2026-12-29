package br.com.wdc.framework.api.server;

/**
 * The implementation of an action made for one call, from its context: registered by its factory,
 * {@code registry.register(ReceiptQuery.CONTRACT, ReceiptQueryImpl::new)}, and made by whoever runs the action for each
 * call. What belongs to the call (the context, the repositories made of it, the user, the clock) is kept in its final
 * fields, made in its constructor, and its steps are instance methods that read them, with no parameter to hand them
 * on.
 *
 * <pre>{@code
 * final class ReceiptQueryImpl implements ApiCall<ReceiptQuery, Receipt> {
 *
 *     private final ApiContext context;
 *
 *     ReceiptQueryImpl(ApiContext context) {
 *         this.context = context;
 *     }
 *
 *     public Receipt run(ReceiptQuery action) {
 *         ...
 *     }
 * }
 * }</pre>
 *
 * The constructor runs before the call's transaction is opened, so it only keeps what it makes of the context and
 * reads nothing; the reads are {@link #run}'s. A write that keeps its own transactions implements
 * {@link ApiImpl.OwnTransactions}, read from what the factory made. An implementation with nothing per call is an
 * {@link ApiImpl}, one instance for every call.
 *
 * @param <A> the action of the contract
 * @param <B> the body of the action's answer
 */
@FunctionalInterface
public interface ApiCall<A, B> {

    /**
     * Runs the action, as {@link ApiImpl#run} does: an expected failure is an
     * {@link br.com.wdc.framework.api.ApiException}, anything else reaches the caller as
     * {@link br.com.wdc.framework.api.Api.Error#INTERNAL}.
     */
    B run(A action);
}
