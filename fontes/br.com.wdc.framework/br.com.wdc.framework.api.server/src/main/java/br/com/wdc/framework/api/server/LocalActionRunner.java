package br.com.wdc.framework.api.server;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionProgress;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

/**
 * Runs actions in the server's process, through the {@link ApiInvoker}, for the user of the application's session,
 * resolved at each call from its access token; a token refused as expired is renewed once through the session, as
 * over REST. The server's own presentations (a remote view, a desktop application) hold one.
 * <p>
 * The contract writes each action into its request first, as over REST, so a request it would not send (a required
 * value missing) is refused the same way. The action and the answer then pass as they are, with no copy. With
 * {@code throughCodecs}, both go through the contract, as over REST — the action into its request and back, the
 * answer through its codec —: a test runs in the process and still proves them. The {@code Outcome} is made by the
 * contract, with the headers the implementation added and both times measured here.
 * <p>
 * An action that reports how far it got, run with {@link #run(ApiAction.Reporting, ProgressSink)}, hands each report to
 * the sink as the implementation gives it, in the implementation's thread (with {@code throughCodecs}, through the
 * contract's codec of a report); the implementation's {@code wanted()} is the sink's.
 * <p>
 * Given the application's clock, an action runs at it ({@code ApiContext.clock()}, {@code today()}): the presentation
 * and the actions it runs in its process agree on "now", a test's fixed moment included. Without one, the server's
 * ({@link ApiLocales#clockOf}).
 */
public final class LocalActionRunner implements ActionRunner {

    private final ApiInvoker invoker;
    private final ApiSession session;
    private final boolean throughCodecs;
    private final Supplier<String> clientAddress;
    private final Supplier<ClientLocale> locale;
    private final Supplier<Clock> clock;

    /** A runner that hands each action to its implementation as it is. */
    public LocalActionRunner(ApiInvoker invoker, ApiSession session) {
        this(invoker, session, false);
    }

    /**
     * @param invoker       what runs the implementations
     * @param session       the application's session: its access token says who calls
     * @param throughCodecs whether the action and its answer go through the contract's codecs, as over REST
     */
    public LocalActionRunner(ApiInvoker invoker, ApiSession session, boolean throughCodecs) {
        this(invoker, session, throughCodecs, () -> null);
    }

    /**
     * @param invoker       what runs the implementations
     * @param session       the application's session: its access token says who calls
     * @param throughCodecs whether the action and its answer go through the contract's codecs, as over REST
     * @param clientAddress the address of the application's client, asked at each call, for what an action counts per
     *                      address (the sign-in's limit): a remote view gives its socket's; {@code null} for an
     *                      application with no client elsewhere
     */
    public LocalActionRunner(ApiInvoker invoker, ApiSession session, boolean throughCodecs,
            Supplier<String> clientAddress) {
        this(invoker, session, throughCodecs, clientAddress, () -> ClientLocale.UNKNOWN);
    }

    /**
     * The runner of an application whose client is elsewhere: each call counted under {@code clientAddress}, and run
     * in the language and time zone {@code locale} gives (the application's, chosen by it), both asked at each call.
     */
    public LocalActionRunner(ApiInvoker invoker, ApiSession session, boolean throughCodecs,
            Supplier<String> clientAddress, Supplier<ClientLocale> locale) {
        this(invoker, session, throughCodecs, clientAddress, locale, () -> null);
    }

    /**
     * The runner of an application whose client is elsewhere, at the application's clock: each action runs at the
     * moment {@code clock} gives, asked at each call, in the time zone of the call ({@code null} for the server's
     * clock).
     */
    public LocalActionRunner(ApiInvoker invoker, ApiSession session, boolean throughCodecs,
            Supplier<String> clientAddress, Supplier<ClientLocale> locale, Supplier<Clock> clock) {
        this.locale = Objects.requireNonNull(locale, "locale");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.invoker = Objects.requireNonNull(invoker, "invoker");
        this.session = Objects.requireNonNull(session, "session");
        this.throughCodecs = throughCodecs;
        this.clientAddress = Objects.requireNonNull(clientAddress, "clientAddress");
    }

    @Override
    public <O> O run(ApiAction<O> action) {
        return runReporting(action, ProgressSink.none());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <O, P> O run(ApiAction.Reporting<O, P> action, ProgressSink<? super P> progress) {
        Objects.requireNonNull(progress, "progress");
        var reports = (ActionProgress<P>) action.contract().progress();
        ProgressSink<Object> sink;
        if (reports == null) {
            sink = ProgressSink.none();
        } else if (throughCodecs) {
            sink = (ProgressSink<Object>) (ProgressSink<?>) ((ProgressSink<P>) progress)
                    .<P>from(value -> copyOf(reports.codec(), value));
        } else {
            sink = (ProgressSink<Object>) (ProgressSink<?>) progress;
        }
        return runReporting(action, sink);
    }

    @SuppressWarnings("unchecked")
    private <O> O runReporting(ApiAction<O> action, ProgressSink<Object> progress) {
        var contract = (ActionContract<ApiAction<O>, Object, O>) action.contract();
        contract.validate();
        var started = System.nanoTime();
        var request = contract.requestOf(action);
        var received = throughCodecs ? contract.actionOf(asReceived(request)) : action;

        var token = contract.isPublic() ? null : session.accessToken();
        var address = clientAddress.get();
        var told = locale.get();
        var now = clock.get();
        ApiInvoker.Answer answer;
        try {
            answer = invoker.invoke(contract, received, invoker.callerOf(token), address, told, now, progress);
        } catch (ApiException failure) {
            if (failure.is(Api.Error.SESSION_EXPIRED) && token != null && session.renew(token)) {
                answer = invoker.invoke(contract, received, invoker.callerOf(session.accessToken()), address, told,
                        now, progress);
            } else {
                throw failure;
            }
        }

        var body = throughCodecs ? copyOfAnswer(contract, answer.body()) : answer.body();
        if (body == null && !contract.answer().isNone() && !contract.answer().isBytes()
                && !contract.answer().isOptional()) {
            throw new IllegalStateException(contract + " (" + contract.actionName()
                    + ") answered no body, and its answer is not optional");
        }
        var total = Duration.ofNanos(System.nanoTime() - started);
        return contract.outcomeOf(new ApiReply<>(body, new ApiTiming(answer.time(), total), answer.headers()));
    }

    /** The request as the server reads it: the values as text, the body as JSON. */
    private static ActionRequest asReceived(ActionRequest request) {
        var received = new ActionRequest();
        request.path().forEach(received::pathValue);
        for (var pair : request.query()) {
            received.queryValue(pair[0], pair[1]);
        }
        return received.bodyJson(request.bodyJson());
    }

    /** {@code value} as the other end of REST reads it: written and read with {@code codec}. */
    private static <P> P copyOf(JsonCodec<P> codec, P value) {
        var out = new JsonStreamWriter();
        codec.write(out, value);
        return codec.read(new JsonStreamReader(out.result()));
    }

    private static Object copyOfAnswer(ActionContract<?, Object, ?> contract, Object body) {
        var answer = contract.answer();
        if (answer.isBytes() || answer.isNone() || body == null) {
            return body;
        }
        var out = new JsonStreamWriter();
        answer.codec().write(out, body);
        return answer.codec().read(new JsonStreamReader(out.result()));
    }

}
