package br.com.wdc.framework.api.server;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.exception.AccessDeniedException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.exception.OfflineException;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * Runs the implementation of an action, the same way for the dispatcher and for the runner in the same process: it
 * resolves the user of the access token, refuses an action that is not public without one, runs a write inside the
 * module's transaction, and lets only expected failures reach the caller as they are.
 */
public final class ApiInvoker {

    private static final Log LOG = Log.getLogger(ApiInvoker.class);

    private final Supplier<TransactionService> transactions;
    private final ApiAuthenticator authenticator;
    private final Map<ActionContract<?, ?, ?>, ApiImpl<Object, Object>> implementations;

    ApiInvoker(Supplier<TransactionService> transactions, ApiAuthenticator authenticator,
            Map<ActionContract<?, ?, ?>, ApiImpl<Object, Object>> implementations) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
        this.implementations = implementations;
    }

    /**
     * The user of an access token; {@code null} for no token, or one the server does not know (expired, or its session
     * ended).
     *
     * @throws ApiException {@link Api.Error#UNAVAILABLE} when the database does not answer ({@link OfflineException});
     *                      {@link Api.Error#INTERNAL} for any other failure, whose detail stays in the log
     */
    public SecurityContext callerOf(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return null;
        }
        try {
            return authenticator.resolve(accessToken);
        } catch (OfflineException offline) {
            LOG.warn("The access token could not be resolved: the database does not answer: {}", offline.getMessage());
            throw new ApiException(Api.Error.UNAVAILABLE, Api.Error.UNAVAILABLE.message(), offline);
        } catch (RuntimeException | Error unexpected) {
            LOG.error("The access token could not be resolved", unexpected);
            throw new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), unexpected);
        }
    }

    /**
     * Runs the action for the user of {@code accessToken} ({@link #callerOf}).
     *
     * @see #invoke(ActionContract, Object, SecurityContext, String)
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, String accessToken, String clientAddress) {
        return invoke(contract, action, callerOf(accessToken), clientAddress);
    }

    /**
     * Runs the action.
     *
     * @param contract      the contract of the action
     * @param action        the action, with the values of its request
     * @param caller        the signed-in user, resolved from the session; {@code null} for none
     * @param clientAddress the address of whoever called over REST; {@code null} in the same process
     * @return the answer: its body, the headers the implementation put, and how long it took
     * @throws ApiException an expected failure; {@link Api.Error#SESSION_EXPIRED} for an action that is not public
     *                      called without a user; {@link Api.Error#UNAVAILABLE} when the database does not answer
     *                      ({@link OfflineException}); {@link Api.Error#FORBIDDEN} for an {@link AccessDeniedException};
     *                      {@link Api.Error#INVALID_INPUT} for a request the domain refuses
     *                      ({@link InvalidRequestException}); {@link Api.Error#INTERNAL} for any other
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            String clientAddress) {
        if (caller == null && !contract.isPublic()) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        var implementation = implementations.get(contract);
        if (implementation == null) {
            throw new IllegalStateException(contract + " has no implementation");
        }
        var context = new ApiContext(caller, clientAddress);
        var started = System.nanoTime();
        try {
            Object body;
            if (contract.isWrite() && !(implementation instanceof ApiImpl.OwnTransactions)) {
                body = transactions.get().requiredCall(tx -> implementation.run(action, context));
            } else {
                body = implementation.run(action, context);
            }
            return new Answer(body, Map.copyOf(context.answerHeaders()), Duration.ofNanos(System.nanoTime() - started));
        } catch (ApiException failure) {
            if (!contract.declares(failure.error())) {
                // a failure the action does not declare is the server's mistake: the client is told it as one
                LOG.error(describe(contract) + " answered " + failure.code() + ", which it does not declare", failure);
                throw new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), failure);
            }
            throw failure;
        } catch (OfflineException offline) {
            LOG.warn("{}: the database does not answer: {}", describe(contract), offline.getMessage());
            throw new ApiException(Api.Error.UNAVAILABLE, Api.Error.UNAVAILABLE.message(), offline);
        } catch (AccessDeniedException denied) {
            LOG.warn("{}: {}", describe(contract), denied.getMessage());
            throw new ApiException(Api.Error.FORBIDDEN, Api.Error.FORBIDDEN.message(), denied);
        } catch (InvalidRequestException invalid) {
            LOG.warn("{}: {}", describe(contract), invalid.getMessage());
            throw new ApiException(Api.Error.INVALID_INPUT, Api.Error.INVALID_INPUT.message(), invalid);
        } catch (RuntimeException | Error unexpected) {
            LOG.error(describe(contract) + " failed", unexpected);
            throw new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), unexpected);
        }
    }

    private static String describe(ActionContract<?, ?, ?> contract) {
        return contract + " (" + contract.actionName() + ")";
    }

    /**
     * What a run of an implementation gave.
     *
     * @param body    the answer's body
     * @param headers the headers the implementation put ({@link ApiContext#header})
     * @param time    how long the implementation took, its transaction included
     */
    public record Answer(Object body, Map<String, String> headers, Duration time) {
    }

}
