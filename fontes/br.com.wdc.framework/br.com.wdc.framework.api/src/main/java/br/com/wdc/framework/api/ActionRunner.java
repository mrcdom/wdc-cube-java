package br.com.wdc.framework.api;

import br.com.wdc.framework.commons.concurrent.ProgressSink;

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

    /**
     * Runs an action that reports how far it got, handing its reports to {@code progress} while it runs, and telling
     * the implementation whether the answer is still wanted ({@link ProgressSink#wanted()}). A runner that cannot
     * follow the reports runs the action as {@link #run(ApiAction)} does: no report comes.
     *
     * @param progress where the reports go: a presenter passes its delivery's ({@code Delivery.Progress}), and the
     *                 reports reach it guarded as its own are
     * @return the action's {@code Outcome}
     * @throws ApiException with an item the action declares, or one of {@link Api.Error}
     */
    default <O, P> O run(ApiAction.Reporting<O, P> action, ProgressSink<? super P> progress) {
        return run(action);
    }

}
