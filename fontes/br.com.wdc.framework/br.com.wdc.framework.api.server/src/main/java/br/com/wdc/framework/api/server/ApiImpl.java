package br.com.wdc.framework.api.server;

/**
 * The implementation of an action on the server, one instance for every call: it keeps no state, and each call brings
 * the action, with the values of its request, and its context. An implementation that keeps what belongs to the call
 * in its fields is an {@link ApiCall}, made for each call from its context by the factory it is registered with. It decides who may do what — for this use — and
 * reaches the repositories and services itself. A write (an action called with {@code POST}, {@code PUT},
 * {@code PATCH} or {@code DELETE}) runs inside the module's transaction, opened by whoever runs the implementation.
 *
 * It answers the body of the action's answer alone ({@code null} for an action that answers none); the action's
 * contract makes its {@code Outcome} of it.
 *
 * @param <A> the action of the contract
 * @param <B> the body of the action's answer
 */
@FunctionalInterface
public interface ApiImpl<A, B> {

    /**
     * Runs the action. An expected failure is an {@link br.com.wdc.framework.api.ApiException}; anything else reaches
     * the caller as {@link br.com.wdc.framework.api.Api.Error#INTERNAL}, with the detail only in the log.
     */
    B run(A action, ApiContext context);

    /**
     * Marks the implementation of a write that keeps its own transactions, and is not run inside one: one whose
     * failure must leave records behind. A sign-in refused for a wrong password still counts the failure and spends the
     * nonce; a transaction around it would take both back.
     */
    interface OwnTransactions {
    }

}
