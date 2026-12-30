package br.com.wdc.framework.api.server;

/**
 * The implementation of an action on the server, made for one call, from its context: registered by its factory,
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
 * It decides who may do what, for this use, and reaches the repositories and services itself. The constructor runs
 * before the call's transaction is opened, so it only keeps what it makes of the context and reads nothing; the reads
 * are {@link #run}'s. A write (an action called with {@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}) runs
 * inside the module's transaction, opened by whoever runs the implementation, unless it implements
 * {@link OwnTransactions}. It answers the body of the action's answer alone ({@code null} for an action that answers
 * none); the action's contract makes its {@code Outcome} of it.
 *
 * @param <A> the action of the contract
 * @param <B> the body of the action's answer
 */
@FunctionalInterface
public interface ApiCall<A, B> {

    /**
     * Runs the action. An expected failure is an {@link br.com.wdc.framework.api.ApiException}; anything else reaches
     * the caller as {@link br.com.wdc.framework.api.Api.Error#INTERNAL}, with the detail only in the log.
     */
    B run(A action);

    /**
     * Marks the implementation of a write that keeps its own transactions, and is not run inside one: one whose
     * failure must leave records behind. A sign-in refused for a wrong password still counts the failure and spends the
     * nonce; a transaction around it would take both back. It is read from what the factory made.
     */
    interface OwnTransactions {
    }
}
