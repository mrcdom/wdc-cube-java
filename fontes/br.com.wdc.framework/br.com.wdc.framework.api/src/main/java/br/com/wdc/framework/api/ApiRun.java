package br.com.wdc.framework.api;

/**
 * What runs an action. Each action keeps its own in a static {@code RUN}: it starts as the action's {@code remote}, the
 * call over REST through {@link HttpCall}, and the server binds it to the action's implementation when it starts, so
 * that whoever calls the action in the server's process does not go through the network.
 *
 * @param <A> the action, with the values of its request
 * @param <R> the answer of the action
 */
@FunctionalInterface
public interface ApiRun<A, R> {

    /**
     * Runs the action.
     *
     * @param action  the action, with the values of its request
     * @param session the session of whoever calls; {@link ApiSession#ANONYMOUS} when there is none
     * @return the action's {@code Outcome}: its answer, how long it took, and what else the answer's headers tell
     */
    R run(A action, ApiSession session);

}
