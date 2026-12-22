package br.com.wdc.framework.api;

/**
 * Runs actions for one presentation, which holds one: in the server's process ({@code LocalActionRunner}, of
 * {@code framework-api-server}) or over REST ({@link HttpActionRunner}). The presenter does not know which, and there
 * is no state of the actions anywhere else: each application is given its runner.
 */
@FunctionalInterface
public interface ActionRunner {

    /**
     * Runs the action.
     *
     * @return the action's {@code Outcome}: its answer, how long it took, and what else the answer's headers tell
     * @throws ApiException with an item the action declares, or one of {@link Api.Error}
     */
    <O> O run(ApiAction<O> action);

}
