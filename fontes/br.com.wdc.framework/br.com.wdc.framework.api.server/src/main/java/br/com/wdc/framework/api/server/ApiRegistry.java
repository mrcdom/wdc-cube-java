package br.com.wdc.framework.api.server;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * Ties each action of a contract to its implementation on the server. The composition root registers them all, then
 * {@link #start()} records every action — a mismatch stops the start — and {@link #bindLocal} makes the actions called
 * in this process run their implementations instead of going over REST.
 *
 * <pre>
 * var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator)
 *         .register(ProductQuery.class, new ProductQueryImpl())
 *         .register(PurchaseCreate.class, new PurchaseCreateImpl());
 * registry.start();
 * registry.bindLocal();
 * </pre>
 */
public final class ApiRegistry {

    /** What each action's {@code RUN} held the first time a registry saw it: its call over REST. */
    private static final Map<Class<?>, ApiRun<Object, Object>> REMOTES = new ConcurrentHashMap<>();

    private final Supplier<TransactionService> transactions;
    private final ApiAuthenticator authenticator;
    private final Map<Class<?>, ApiImpl<Object, Object>> implementations = new LinkedHashMap<>();
    private List<ActionModel> models;
    private ApiInvoker invoker;

    /**
     * @param transactions  the transactions of the module the implementations write to
     * @param authenticator what tells the user of an access token
     */
    public ApiRegistry(Supplier<TransactionService> transactions, ApiAuthenticator authenticator) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
    }

    /**
     * Registers the implementation of an action.
     *
     * @throws IllegalStateException when the action already has one, or the registry has started
     */
    @SuppressWarnings("unchecked")
    public synchronized <A> ApiRegistry register(Class<A> action, ApiImpl<A, ?> implementation) {
        if (models != null) {
            throw new IllegalStateException("The registry has started: " + action.getName() + " came too late");
        }
        if (implementations.putIfAbsent(action, (ApiImpl<Object, Object>) implementation) != null) {
            throw new IllegalStateException("The action " + action.getName() + " was registered twice");
        }
        return this;
    }

    /**
     * Records every action registered, once, and gives what it learned. Two actions on the same method and route stop
     * the start.
     */
    public synchronized List<ActionModel> start() {
        if (models != null) {
            return models;
        }
        var recorded = new ArrayList<ActionModel>();
        var routes = new LinkedHashMap<String, Class<?>>();
        for (var type : implementations.keySet()) {
            var model = ActionRecorder.record(type, remoteOf(type));
            var key = model.method() + " " + model.route().route().replaceAll("\\{[^}]*}", "{}");
            var other = routes.putIfAbsent(key, type);
            if (other != null) {
                throw new IllegalStateException(type.getName() + " and " + other.getName() + " share " + key);
            }
            recorded.add(model);
        }
        models = List.copyOf(recorded);
        invoker = new ApiInvoker(transactions, authenticator, Map.copyOf(implementations));
        return models;
    }

    /** What the recording learned about each action; the registry must have started. */
    public List<ActionModel> models() {
        return Objects.requireNonNull(models, "The registry has not started");
    }

    /** What runs the implementations; the registry must have started. */
    public ApiInvoker invoker() {
        return Objects.requireNonNull(invoker, "The registry has not started");
    }

    /**
     * Binds each action's {@code RUN} to its implementation, so that whoever calls it in this process does not go over
     * REST. An access token refused as expired is renewed once through the session, as over REST.
     */
    public synchronized void bindLocal() {
        var running = invoker();
        for (var model : models()) {
            ActionRecorder.runOf(model.type()).set(new LocalRun(model, running));
        }
    }

    /** Gives each action its call over REST back: for tests, and for a server that stops. */
    public synchronized void unbindLocal() {
        for (var model : models()) {
            ActionRecorder.runOf(model.type()).set(model.remote());
        }
    }

    private static ApiRun<Object, Object> remoteOf(Class<?> type) {
        return REMOTES.computeIfAbsent(type, t -> {
            var held = ActionRecorder.runOf(t).get();
            return held instanceof LocalRun local ? local.model.remote() : held;
        });
    }

    /**
     * The {@code RUN} of an action bound to its implementation. It runs the action's own {@code remote}, so that the
     * {@code Outcome} is made in one place whichever way the action goes; its one call reaches the implementation with
     * the action itself, with nothing written or read.
     */
    private record LocalRun(ActionModel model, ApiInvoker invoker) implements ApiRun<Object, Object> {

        @Override
        public Object run(Object action, ApiSession session) {
            return HttpCall.using(new LocalCall(this, action), () -> model.remote().run(action, session));
        }

        ApiInvoker.Answer invoke(Object action, ApiSession session) {
            var token = session == null ? null : session.accessToken();
            try {
                return invoker.invoke(model, action, session, null);
            } catch (ApiException failure) {
                if (failure.is(Api.Error.SESSION_EXPIRED) && token != null && session.renew(token)) {
                    return invoker.invoke(model, action, session, null);
                }
                throw failure;
            }
        }
    }

    /**
     * The one call of an action's {@code remote} in the same process: the route, its values and the body are the
     * action's own, already in hand, so it only hands the action to its implementation and times it.
     */
    private record LocalCall(LocalRun run, Object action) implements HttpCall, HttpCall.Request {

        @Override
        public Request get(String route) {
            return this;
        }

        @Override
        public Request post(String route) {
            return this;
        }

        @Override
        public Request put(String route) {
            return this;
        }

        @Override
        public Request patch(String route) {
            return this;
        }

        @Override
        public Request delete(String route) {
            return this;
        }

        @Override
        public Request path(String name, Object value) {
            return this;
        }

        @Override
        public Request query(String name, Object value) {
            return this;
        }

        @Override
        public <T> Request body(T value, JsonCodec<T> codec) {
            return this;
        }

        @Override
        public Request errors(ApiError... errors) {
            return this;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <R> ApiReply<R> call(ApiSession session, JsonCodec<R> answer) {
            var started = System.nanoTime();
            var done = run.invoke(action, session);
            var total = Duration.ofNanos(System.nanoTime() - started);
            return new ApiReply<>((R) done.body(), new ApiTiming(done.time(), total), done.headers());
        }
    }

}
