package br.com.wdc.framework.api.server;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * The implementations of the server's actions, one per action's contract. It is the only place that does an action:
 * the presenters that run in the server's process ({@link LocalActionRunner}) and the REST routes
 * ({@link ApiDispatcher}) both come here, through its {@link ApiInvoker}.
 *
 * <pre>
 * var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator)
 *         .register(ProductQuery.CONTRACT, ProductQueryImpl::new)
 *         .register(PurchaseCreate.CONTRACT, PurchaseCreateImpl::new);
 * registry.requireExactly(StoreApi.ALL);
 * </pre>
 *
 * An implementation is registered by its factory, which makes an {@link ApiCall} for each call from its context.
 * {@link #requireExactly} starts it: from then on it takes no more implementations.
 */
public final class ApiRegistry {

    private static final String VARIABLE = "\\{[A-Za-z][A-Za-z0-9]*\\}";

    private final Supplier<TransactionService> transactions;
    private final ApiAuthenticator authenticator;
    private final Map<ActionContract<?, ?, ?>, ApiInvoker.Registered> implementations = new LinkedHashMap<>();
    private volatile ApiInvoker invoker;

    /**
     * @param transactions  the transactions of the module the implementations write to
     * @param authenticator what tells the user of an access token
     */
    public ApiRegistry(Supplier<TransactionService> transactions, ApiAuthenticator authenticator) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
    }

    /**
     * Registers what the action of {@code contract} does, by a factory that makes its implementation for each call
     * from the call's context: {@code register(ReceiptQuery.CONTRACT, ReceiptQueryImpl::new)}. What every call shares
     * (a limit, a service) goes in the factory: {@code context -> new SignInImpl(limit, context)}. One implementation
     * per contract. A write runs inside the module's transaction, opened before the implementation is made.
     *
     * @throws IllegalStateException when the contract already has one, or the registry has started
     */
    public <A extends ApiAction<O>, B, O> ApiRegistry register(ActionContract<A, B, O> contract,
            Function<ApiContext, ? extends ApiCall<A, B>> factory) {
        return put(contract, factory, false);
    }

    /**
     * Registers, as {@link #register} does, the implementation of a write that keeps its own transactions and is run
     * inside none: one whose failure must leave records behind. A sign-in refused for a wrong password still counts the
     * failure and spends the nonce; a transaction around it would take both back. It is said here, where every action
     * that keeps its own is listed, because it is a fact of the action, known before its implementation is made.
     *
     * @throws IllegalStateException when the contract already has one, or the registry has started
     */
    public <A extends ApiAction<O>, B, O> ApiRegistry registerOwnTransactions(ActionContract<A, B, O> contract,
            Function<ApiContext, ? extends ApiCall<A, B>> factory) {
        return put(contract, factory, true);
    }

    @SuppressWarnings("unchecked")
    private <A extends ApiAction<O>, B, O> ApiRegistry put(ActionContract<A, B, O> contract,
            Function<ApiContext, ? extends ApiCall<A, B>> factory, boolean ownTransactions) {
        Objects.requireNonNull(factory, "factory");
        Function<ApiContext, ApiCall<Object, Object>> made = context -> (ApiCall<Object, Object>) (ApiCall<?, ?>) Objects
                .requireNonNull(factory.apply(context), () -> contract + ": the factory made no implementation");
        return put(contract, new ApiInvoker.Registered(made, ownTransactions));
    }

    private synchronized ApiRegistry put(ActionContract<?, ?, ?> contract, ApiInvoker.Registered registered) {
        Objects.requireNonNull(contract, "contract");
        if (invoker != null) {
            throw new IllegalStateException("The registry has started: " + contract + " came too late");
        }
        if (implementations.putIfAbsent(contract, registered) != null) {
            throw new IllegalStateException(contract + " already has an implementation");
        }
        return this;
    }

    /**
     * Checks that the registry does every action of {@code declared}, and no other, and starts it. It fails when one of
     * {@code declared} has no implementation, an implementation is for a contract not declared there, a contract is
     * not sound ({@link ActionContract#validate()}), or two contracts take the same method and route.
     *
     * @return this registry, started
     */
    public synchronized ApiRegistry requireExactly(Collection<? extends ActionContract<?, ?, ?>> declared) {
        declared.forEach(ActionContract::validate);
        var missing = new TreeSet<String>();
        for (var contract : declared) {
            if (!implementations.containsKey(contract)) {
                missing.add(contract + " (" + contract.actionName() + ")");
            }
        }
        var extra = new TreeSet<String>();
        for (var contract : implementations.keySet()) {
            if (!declared.contains(contract)) {
                extra.add(contract + " (" + contract.actionName() + ")");
            }
        }
        var routes = new LinkedHashMap<String, ActionContract<?, ?, ?>>();
        var twice = new TreeSet<String>();
        for (var contract : declared) {
            var key = contract.method() + " " + contract.route().replaceAll(VARIABLE, "{}");
            var other = routes.putIfAbsent(key, contract);
            if (other != null && other != contract) {
                twice.add(key + " (" + other.actionName() + ", " + contract.actionName() + ")");
            }
        }
        // an action reports what its contract declares, and the route of the tasks is no action's
        var reports = new TreeSet<String>();
        var underTasks = new TreeSet<String>();
        for (var contract : declared) {
            var action = contract.getClass().getEnclosingClass();
            var reporting = action != null && ApiAction.Reporting.class.isAssignableFrom(action);
            if (reporting != (contract.progress() != null)) {
                reports.add(contract + " (" + contract.actionName() + ")");
            }
            if (contract.route().equals(Api.TASKS_ROUTE) || contract.route().startsWith(Api.TASKS_ROUTE + "/")) {
                underTasks.add(contract + " (" + contract.actionName() + ")");
            }
        }
        if (!missing.isEmpty() || !extra.isEmpty() || !twice.isEmpty() || !reports.isEmpty()
                || !underTasks.isEmpty()) {
            var text = new StringBuilder("The implementations do not match the declared actions.");
            if (!missing.isEmpty()) {
                text.append(" Without an implementation: ").append(missing);
            }
            if (!extra.isEmpty()) {
                text.append(" Not declared: ").append(extra);
            }
            if (!twice.isEmpty()) {
                text.append(" The same method and route twice: ").append(twice);
            }
            if (!reports.isEmpty()) {
                text.append(" An ApiAction.Reporting whose contract declares no reports, or reports declared by an")
                        .append(" action that is not one: ")
                        .append(reports);
            }
            if (!underTasks.isEmpty()) {
                text.append(" A route under " + Api.TASKS_ROUTE + ", where the tasks are followed: ")
                        .append(underTasks);
            }
            throw new IllegalStateException(text.toString());
        }
        if (invoker == null) {
            invoker = new ApiInvoker(transactions, authenticator, Map.copyOf(implementations));
        }
        return this;
    }

    /**
     * The implementations registered, by contract, in the order they were ({@link ImplementationChecks}); the registry
     * must have started ({@link #requireExactly}), so they are all the application declares.
     */
    synchronized Map<ActionContract<?, ?, ?>, ApiInvoker.Registered> registered() {
        if (invoker == null) {
            throw new IllegalStateException("The registry has not started: requireExactly was not called, so it may "
                    + "hold fewer implementations than the application declares");
        }
        return new LinkedHashMap<>(implementations);
    }

    /** The contracts it does, in the order they were registered. */
    public synchronized List<ActionContract<?, ?, ?>> contracts() {
        return List.copyOf(new ArrayList<>(implementations.keySet()));
    }

    /** What runs the implementations; the registry must have started ({@link #requireExactly}). */
    public ApiInvoker invoker() {
        return Objects.requireNonNull(invoker, "The registry has not started: requireExactly was not called");
    }

}
