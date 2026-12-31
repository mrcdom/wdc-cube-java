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
 * It decides who may do what, for this use, and reaches the repositories and services itself. <b>Who may is decided in
 * the constructor</b>, which runs before the call's transaction is opened: an action for some roles starts it with
 * {@code context.requireRole(Xxx.ROLES)}, and one that acts for its user keeps {@code context.requireUser().userId()}
 * in a final field made there, so a refusal opens no transaction. Both read only the context: the constructor keeps
 * what it makes of the context and reads nothing from the database; the reads are {@link #run}'s.
 * {@link ImplementationChecks} holds it for every implementation of a registry, in one test. A write
 * (an action called with {@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}) runs inside the module's
 * transaction, opened by whoever runs the implementation, unless it was registered as keeping its own
 * ({@link ApiRegistry#registerOwnTransactions}). It answers the body of the action's answer alone ({@code null} for an
 * action that answers none); the action's contract makes its {@code Outcome} of it.
 * <p>
 * Each action has a class of its own, never a lambda: the class names the action it does, holds the call's state in
 * its fields and is found by its name.
 *
 * @param <A> the action of the contract
 * @param <B> the body of the action's answer
 */
public interface ApiCall<A, B> {

    /**
     * Runs the action. An expected failure is an {@link br.com.wdc.framework.api.ApiException}; anything else reaches
     * the caller as {@link br.com.wdc.framework.api.Api.Error#INTERNAL}, with the detail only in the log.
     */
    B run(A action);
}
