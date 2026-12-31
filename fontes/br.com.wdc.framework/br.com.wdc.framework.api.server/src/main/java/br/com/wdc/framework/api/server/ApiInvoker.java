package br.com.wdc.framework.api.server;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.exception.AccessDeniedException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.exception.NotFoundException;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * Runs the implementation of an action, the same way for the dispatcher and for the runner in the same process: it
 * resolves the user of the access token, refuses an action that is not public without one, runs a write inside the
 * module's transaction, and lets only expected failures reach the caller as they are.
 * <p>
 * A failure leaves as an {@link ApiException}:
 * <ol>
 * <li>the domain's turned into the item of {@link Api.Error} it means, with the item's own text — the domain's may tell
 * what the caller may not know: an {@link AccessDeniedException} is {@link Api.Error#FORBIDDEN}, a
 * {@link NotFoundException} {@link Api.Error#NOT_FOUND}, a {@link TooManyRequestsException}
 * {@link Api.Error#TOO_MANY_REQUESTS} (with the {@code seconds} to wait, when it knows them), and an
 * {@link InvalidRequestException} {@link Api.Error#INVALID_INPUT}, the one that keeps the domain's detail, which says
 * what to change in the request; the data out of reach ({@link DatabaseOutage}) is {@link Api.Error#UNAVAILABLE};
 * anything else {@link Api.Error#INTERNAL}, with the detail only in the log;</li>
 * <li>then, what the implementation answers goes as it is when the action may answer it
 * ({@link ActionContract#declares}): one of its declared failures, or one of {@link Api.Error} that is not
 * {@link Api.Error#isDeclaredByTheAction() declared by the action}. Any other is the server's mistake, logged and
 * {@link Api.Error#INTERNAL}.</li>
 * </ol>
 */
public final class ApiInvoker {

    private static final Log LOG = Log.getLogger(ApiInvoker.class);

    private final Supplier<TransactionService> transactions;
    private final ApiAuthenticator authenticator;
    private final Map<ActionContract<?, ?, ?>, Registered> implementations;
    private volatile ApiLocales locales = ApiLocales.DEFAULT;

    ApiInvoker(Supplier<TransactionService> transactions, ApiAuthenticator authenticator,
            Map<ActionContract<?, ?, ?>, Registered> implementations) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
        this.implementations = implementations;
    }

    /**
     * What the registry keeps of an implementation: the factory that makes it for each call, and whether it keeps its
     * own transactions ({@link ApiRegistry#registerOwnTransactions}), which is known before it is made.
     */
    record Registered(Function<ApiContext, ApiCall<Object, Object>> factory, boolean ownTransactions) {
    }

    /** The languages the server answers in, and its defaults: {@link ApiLocales#DEFAULT} until it is given its own. */
    public ApiLocales locales() {
        return locales;
    }

    /** What makes the language and the time zone of each call from what its client tells. */
    public void setLocales(ApiLocales locales) {
        this.locales = Objects.requireNonNull(locales, "locales");
    }

    /**
     * The user of an access token; {@code null} for no token, or one the server does not know (expired, or its session
     * ended).
     *
     * @throws ApiException a failure translated as an action's is: {@link Api.Error#UNAVAILABLE} when the database is
     *                      out of reach ({@link DatabaseOutage}); {@link Api.Error#INTERNAL} for an unexpected one,
     *                      whose detail stays in the log
     */
    public SecurityContext callerOf(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return null;
        }
        try {
            return authenticator.resolve(accessToken);
        } catch (RuntimeException | Error failure) {
            throw translated("The access token", failure);
        }
    }

    /**
     * Runs the action for the user of {@code accessToken} ({@link #callerOf}).
     *
     * @see #invoke(ActionContract, Object, SecurityContext, String)
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, String accessToken, String clientAddress) {
        return invoke(contract, action, callerOf(accessToken), clientAddress, ClientLocale.UNKNOWN);
    }

    /**
     * Runs the action for the user of {@code accessToken} ({@link #callerOf}), with the language and time zone the
     * client told.
     *
     * @see #invoke(ActionContract, Object, SecurityContext, String, ClientLocale)
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, String accessToken, String clientAddress,
            ClientLocale told) {
        return invoke(contract, action, callerOf(accessToken), clientAddress, told);
    }

    /**
     * Runs the action in the server's default language and time zone.
     *
     * @see #invoke(ActionContract, Object, SecurityContext, String, ClientLocale)
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            String clientAddress) {
        return invoke(contract, action, caller, clientAddress, ClientLocale.UNKNOWN);
    }

    /**
     * Runs the action.
     *
     * @param contract      the contract of the action
     * @param action        the action, with the values of its request
     * @param caller        the signed-in user, resolved from the session; {@code null} for none. A public action is
     *                      run with none, whoever calls it
     * @param clientAddress the address of whoever called: over REST, the client's (behind a trusted proxy, the one it
     *                      tells); in the same process, the one the application gives its runner, {@code null}
     *                      for none
     * @param told          the language and time zone the client told ({@code Accept-Language} and
     *                      {@value Api#TIME_ZONE_HEADER} over REST); {@link #locales()} makes the call's of them
     * @return the answer: its body, the headers the implementation put, and how long it took
     * @throws ApiException an expected failure, as the class tells; {@link Api.Error#SESSION_EXPIRED} for an action
     *                      that is not public called without a user
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            String clientAddress, ClientLocale told) {
        return invoke(contract, action, caller, clientAddress, told, ProgressSink.none());
    }

    /**
     * Runs the action, handing what its implementation reports to {@code progress}
     * ({@link ApiContext#progress(br.com.wdc.framework.api.ApiAction.Reporting)}).
     *
     * @see #invoke(ActionContract, Object, SecurityContext, String, ClientLocale)
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            String clientAddress, ClientLocale told, ProgressSink<Object> progress) {
        return invoke(contract, action, caller, clientAddress, told, null, progress);
    }

    /**
     * Runs the action at {@code clock}'s moment, in the call's time zone: the clock of the application that runs it in
     * the process ({@link LocalActionRunner}); {@code null} for the server's ({@link ApiLocales#clockOf}).
     *
     * @see #invoke(ActionContract, Object, SecurityContext, String, ClientLocale, ProgressSink)
     */
    public Answer invoke(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            String clientAddress, ClientLocale told, Clock clock, ProgressSink<Object> progress) {
        if (caller == null && !contract.isPublic()) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        var registered = implementations.get(contract);
        if (registered == null) {
            throw new IllegalStateException(contract + " has no implementation");
        }
        var resolved = locales.resolve(told);
        var callClock = locales.clockOf(resolved);
        if (clock != null) {
            callClock = clock.withZone(callClock.getZone());
        }
        var context = new ApiContext(contract.isPublic() ? null : caller, clientAddress, resolved, callClock,
                new LinkedHashMap<>(), progress);
        var started = System.nanoTime();
        try {
            // made before the transaction: a constructor reads nothing, and one that refuses the call refuses it before
            // any transaction opens
            var implementation = registered.factory()
                    .apply(context);
            Object body;
            if (contract.isWrite() && !registered.ownTransactions()) {
                body = transactions.get().requiredCall(tx -> implementation.run(action));
            } else {
                body = implementation.run(action);
            }
            return new Answer(body, Map.copyOf(context.answerHeaders()), Duration.ofNanos(System.nanoTime() - started));
        } catch (RuntimeException | Error failure) {
            throw failureOf(contract, failure);
        }
    }

    /** What {@code failure} of the implementation of {@code contract} tells the caller. */
    static ApiException failureOf(ActionContract<?, ?, ?> contract, Throwable failure) {
        var translated = translated(describe(contract), failure);
        if (contract.declares(translated.error())) {
            return translated;
        }
        // a failure the action does not declare is the server's mistake: the client is told it as one
        LOG.error(describe(contract) + " answered " + translated.code() + ", which it does not declare", failure);
        return new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), failure);
    }

    /** {@code failure} as the {@link ApiException} it means; {@code what} names what failed, for the log. */
    private static ApiException translated(String what, Throwable failure) {
        return switch (failure) {
            case ApiException expected -> expected;
            case AccessDeniedException denied -> {
                LOG.warn("{}: {}", what, denied.getMessage());
                yield new ApiException(Api.Error.FORBIDDEN, Api.Error.FORBIDDEN.message(), denied);
            }
            case NotFoundException notFound -> {
                LOG.warn("{}: {}", what, notFound.getMessage());
                yield new ApiException(Api.Error.NOT_FOUND, Api.Error.NOT_FOUND.message(), notFound);
            }
            case TooManyRequestsException tooMany -> {
                LOG.warn("{}: {}", what, tooMany.getMessage());
                var seconds = tooMany.retryAfterSeconds();
                yield new ApiException(Api.Error.TOO_MANY_REQUESTS,
                        seconds == null ? Map.of() : Map.of("seconds", String.valueOf(seconds)));
            }
            case InvalidRequestException invalid -> {
                LOG.warn("{}: {}", what, invalid.getMessage());
                // the one that keeps its detail: it says what to change in the request
                var detail = invalid.getMessage() == null || invalid.getMessage().isBlank()
                        ? Api.Error.INVALID_INPUT.message()
                        : invalid.getMessage();
                yield new ApiException(Api.Error.INVALID_INPUT, detail, invalid);
            }
            default -> {
                if (DatabaseOutage.isOutage(failure)) {
                    LOG.warn(what + ": the data is out of reach", failure);
                    yield new ApiException(Api.Error.UNAVAILABLE, Api.Error.UNAVAILABLE.message(), failure);
                }
                LOG.error(what + " failed", failure);
                yield new ApiException(Api.Error.INTERNAL, Api.Error.INTERNAL.message(), failure);
            }
        };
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
