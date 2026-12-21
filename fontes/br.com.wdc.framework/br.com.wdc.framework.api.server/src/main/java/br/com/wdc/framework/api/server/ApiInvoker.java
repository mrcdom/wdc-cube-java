package br.com.wdc.framework.api.server;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.exception.AccessDeniedException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.exception.OfflineException;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * Runs the implementation of an action, the same way for the dispatcher and for the binding in the same process: it
 * resolves the user of the session, refuses an action that is not public without one, runs a write inside the
 * module's transaction, and lets only expected failures reach the caller as they are.
 */
public final class ApiInvoker {

    private static final Log LOG = Log.getLogger(ApiInvoker.class);

    private final Supplier<TransactionService> transactions;
    private final ApiAuthenticator authenticator;
    private final Map<Class<?>, ApiImpl<Object, Object>> implementations;

    ApiInvoker(Supplier<TransactionService> transactions, ApiAuthenticator authenticator,
            Map<Class<?>, ApiImpl<Object, Object>> implementations) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
        this.implementations = implementations;
    }

    /**
     * Runs the action.
     *
     * @param model         what the recording learned about the action
     * @param action        the action, with the values of its request
     * @param session       the session of the call
     * @param clientAddress the address of whoever called over REST; {@code null} in the same process
     * @return the answer: its body, the headers the implementation put, and how long it took
     * @throws ApiException an expected failure; {@link Api.Error#UNAVAILABLE} when the database does not answer
     *                      ({@link OfflineException}); {@link Api.Error#FORBIDDEN} for an {@link AccessDeniedException};
     *                      {@link Api.Error#INVALID_INPUT} for a request the domain refuses
     *                      ({@link InvalidRequestException}); {@link Api.Error#INTERNAL} for any other
     */
    public Answer invoke(ActionModel model, Object action, ApiSession session, String clientAddress) {
        var token = session == null ? null : session.accessToken();
        var user = token == null ? null : authenticator.resolve(token);
        if (user == null && !model.isPublic()) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        var context = new ApiContext(user, session == null ? ApiSession.ANONYMOUS : session, clientAddress);
        var implementation = implementations.get(model.type());

        var previous = SecurityContext.CURRENT.get();
        SecurityContext.CURRENT.set(user);
        var started = System.nanoTime();
        try {
            Object body;
            if (model.isWrite() && !(implementation instanceof ApiImpl.OwnTransactions)) {
                body = transactions.get().requiredCall(tx -> implementation.run(action, context));
            } else {
                body = implementation.run(action, context);
            }
            return new Answer(body, Map.copyOf(context.answerHeaders()), Duration.ofNanos(System.nanoTime() - started));
        } catch (ApiException failure) {
            if (!model.declares(failure.error())) {
                // a failure the action does not declare is the server's mistake: the client is told it as one
                LOG.error(model.describe() + " answered " + failure.code() + ", which it does not declare", failure);
                throw new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), failure);
            }
            throw failure;
        } catch (OfflineException offline) {
            LOG.warn("{}: the database does not answer: {}", model.describe(), offline.getMessage());
            throw new ApiException(Api.Error.UNAVAILABLE, Api.Error.UNAVAILABLE.message(), offline);
        } catch (AccessDeniedException denied) {
            LOG.warn("{}: {}", model.describe(), denied.getMessage());
            throw new ApiException(Api.Error.FORBIDDEN, Api.Error.FORBIDDEN.message(), denied);
        } catch (InvalidRequestException invalid) {
            LOG.warn("{}: {}", model.describe(), invalid.getMessage());
            throw new ApiException(Api.Error.INVALID_INPUT, Api.Error.INVALID_INPUT.message(), invalid);
        } catch (RuntimeException | Error unexpected) {
            LOG.error(model.describe() + " failed", unexpected);
            throw new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), unexpected);
        } finally {
            SecurityContext.CURRENT.set(previous);
        }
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
