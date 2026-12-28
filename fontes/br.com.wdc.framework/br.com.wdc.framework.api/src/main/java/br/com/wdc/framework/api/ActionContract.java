package br.com.wdc.framework.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import br.com.wdc.framework.commons.lang.SortTerm;

/**
 * How an action goes over REST, declared once in its class and read by both sides: its method and route, the subject
 * it belongs to, a summary, the path and query parameters and the body its fields go in ({@link #write},
 * {@link #read}), the answer's codec, the failures it may answer, and how its {@code Outcome} is made of the reply
 * ({@link #outcome}). Each is one straight line: a variation is another action.
 *
 * <pre>
 * public static final class Contract extends ActionContract&lt;ProductQuery, ProductItem, Outcome&gt; {
 *     private final ActionParam&lt;Long&gt; productId = path("productId", ParamType.LONG, "The product");
 *
 *     private Contract() {
 *         super(HttpMethod.GET, "/products/{productId}", "product", "Reads a product",
 *                 ActionAnswer.of(ProductItem.CODEC, ProductItem.class), ProductStructs.Error.NOT_FOUND);
 *     }
 *
 *     protected void write(ActionRequest request, ProductQuery action) {
 *         request.set(productId, action.productId());
 *     }
 *
 *     protected ProductQuery read(ActionRequest request) {
 *         return new ProductQuery()
 *                 .withProductId(request.get(productId));
 *     }
 *
 *     protected Outcome outcome(ApiReply&lt;ProductItem&gt; reply) {
 *         return new Outcome(reply.body(), reply.timing());
 *     }
 * }
 * </pre>
 *
 * The server serves it at its route under the API's base ({@code /api}), and checks at start that each contract is
 * sound ({@link #validate()}).
 *
 * @param <A> the action
 * @param <B> the body of the answer: {@code Void} for none, {@code byte[]} for bytes
 * @param <O> the action's {@code Outcome}
 */
public abstract class ActionContract<A extends ApiAction<O>, B, O> {

    private static final Pattern ROUTE = Pattern.compile("(/([A-Za-z0-9_-]+|\\{[A-Za-z][A-Za-z0-9]*\\}))+");
    private static final Pattern VARIABLE = Pattern.compile("\\{([A-Za-z][A-Za-z0-9]*)\\}");

    private final HttpMethod method;
    private final String route;
    private final String subject;
    private final String summary;
    private final ActionAnswer<B> answer;
    private final List<ApiError> errors;
    private final List<ActionParam<?>> params = new ArrayList<>();
    private ActionBody<?> body;
    private ActionProgress<?> progress;
    private boolean isPublic;
    private boolean keepsAnswer = true;
    private String description;
    private volatile boolean validated;

    /**
     * @param method  the HTTP method
     * @param route   under the API's base, {@code /} first, with {@code {name}} for a path parameter
     * @param subject the subject the action belongs to, as its errors' ({@link ApiError#subjectOf}): its tag in the
     *                API's description
     * @param summary one line, for whoever reads the API's description
     * @param answer  the codec and the type of the answer's body
     * @param errors  the failures it may answer: those of its subject, and those of {@link Api.Error} that
     *                {@link Api.Error#isDeclaredByTheAction() the action declares} ({@code FORBIDDEN},
     *                {@code NOT_FOUND}, {@code TOO_MANY_REQUESTS}); the other ones of {@link Api.Error} need no
     *                declaring
     */
    protected ActionContract(HttpMethod method, String route, String subject, String summary, ActionAnswer<B> answer,
            ApiError... errors) {
        this.method = Objects.requireNonNull(method, "method");
        this.route = Objects.requireNonNull(route, "route");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.summary = summary;
        this.answer = Objects.requireNonNull(answer, "answer");
        this.errors = List.of(errors);
    }

    // :: What the action declares

    /**
     * Puts the action's fields where they go: {@code request.set(param, value)}, {@code request.setBody(body, value)}.
     */
    protected abstract void write(ActionRequest request, A action);

    /** The action of a request: {@code new Action().withX(request.get(param))}. */
    protected abstract A read(ActionRequest request);

    /** The {@code Outcome} of the reply: {@code new Outcome(reply.body(), reply.timing())}. */
    protected abstract O outcome(ApiReply<B> reply);

    /** A path parameter: {@code name} is a {@code {variable}} of the route; a request must have it. */
    protected final <T> ActionParam<T> path(String name, ParamType<T> type, String doc) {
        return add(new ActionParam.Single<>(name, ActionParam.Location.PATH, type, doc));
    }

    /** A query parameter that may be absent: {@code null}. */
    protected final <T> ActionParam<T> query(String name, ParamType<T> type, String doc) {
        return add(new ActionParam.Optional<>(name, type, doc));
    }

    /** A query parameter sent once per value ({@code ?productId=1&productId=2}); none is an empty list. */
    protected final <T> ActionParam<List<T>> queryList(String name, ParamType<T> type, String doc) {
        return add(new ActionParam.Many<>(name, type, doc));
    }

    /**
     * A list's order: terms over {@code fields} ({@link ParamType#sortOf}), sent once each
     * ({@code ?sort=BALANCE:desc&sort=NAME}), at most {@code max}; none is an empty list. A field {@code fields} does
     * not have, another direction or more terms is refused, before the implementation.
     */
    protected final <F extends Enum<F>> ActionParam<List<SortTerm<F>>> sortList(String name, F[] fields, int max,
            String doc) {
        return queryList(name, ParamType.sortOf(fields), doc).upTo(max);
    }

    /** The body: one JSON value of {@code type}. At most one; never on a {@code GET}. */
    protected final <T> ActionBody<T> body(JsonCodec<T> codec, Class<T> type, String doc) {
        if (body != null) {
            throw new IllegalStateException(this + " has a body already");
        }
        var declared = new ActionBody<>(codec, ApiType.of(type), doc);
        body = declared;
        return declared;
    }

    /**
     * What the action reports while it runs: one JSON value of {@code type} per report. Declared by an action that is
     * {@link ApiAction.Reporting}, of the same type; once.
     */
    protected final <P> ActionProgress<P> reports(JsonCodec<P> codec, Class<P> type, String doc) {
        if (progress != null) {
            throw new IllegalStateException(this + " reports already");
        }
        var declared = new ActionProgress<>(codec, ApiType.of(type), doc);
        progress = declared;
        return declared;
    }

    /** Declares that the action runs without a session (a sign-in, an image): its implementation gets no user. */
    protected final void markPublic() {
        this.isPublic = true;
    }

    /**
     * Declares that a copy of this write is carried out again instead of getting the first one's answer: a write whose
     * answer must never be given twice, one that gives credentials (a sign-in, a renewal). A copy, captured or not,
     * runs again, and the write's own one-time checks refuse it.
     */
    protected final void keepNoAnswer() {
        this.keepsAnswer = false;
    }

    /** Says more about the action, for the API's description. */
    protected final void describe(String description) {
        this.description = description;
    }

    private <P extends ActionParam<?>> P add(P param) {
        for (var other : params) {
            if (other.name().equals(param.name())) {
                throw new IllegalStateException(this + " declares " + param.name() + " twice");
            }
        }
        params.add(param);
        return param;
    }

    // :: What the runners use

    /**
     * The request of {@code action}, as it goes over the wire; what it cannot send is {@link Api.Error#INVALID_INPUT}.
     */
    public final ActionRequest requestOf(A action) {
        var request = new ActionRequest();
        write(request, action);
        return request;
    }

    /** The action of a request the server received; what it cannot read is {@link Api.Error#INVALID_INPUT}. */
    public final A actionOf(ActionRequest request) {
        return read(request);
    }

    /** The action's {@code Outcome}, made of what its call got back. */
    public final O outcomeOf(ApiReply<B> reply) {
        return outcome(reply);
    }

    // :: What it is

    public final HttpMethod method() {
        return method;
    }

    /** The route, under the API's base: {@code /products/{productId}}. */
    public final String route() {
        return route;
    }

    /** The subject, as its errors': {@code product}. */
    public final String subject() {
        return subject;
    }

    /** One line, for the API's description. */
    public final String summary() {
        return summary;
    }

    /** More about it, for the API's description; {@code null} for nothing more. */
    public final String description() {
        return description;
    }

    public final ActionAnswer<B> answer() {
        return answer;
    }

    /** The failures it declares, besides those of {@link Api.Error} any action may answer. */
    public final List<ApiError> errors() {
        return errors;
    }

    /** The path and query parameters, in the order they were declared. */
    public final List<ActionParam<?>> params() {
        return Collections.unmodifiableList(params);
    }

    /** The body; {@code null} when the action has none. */
    public final ActionBody<?> body() {
        return body;
    }

    /**
     * What it reports while it runs; {@code null} when it reports nothing. Over REST, a request that prefers an
     * answer later ({@code Prefer: respond-async}) is then answered with a task that carries the reports.
     */
    public final ActionProgress<?> progress() {
        return progress;
    }

    /** Whether it runs without a session. */
    public final boolean isPublic() {
        return isPublic;
    }

    /** Whether it is a write: it runs inside a transaction, and is carried out once per call. */
    public final boolean isWrite() {
        return method.isWrite();
    }

    /**
     * Whether it is a write whose answer the server keeps: a copy of the call (the same
     * {@value Api#REQUEST_ID_HEADER}) gets the first one's answer instead of being carried out again. A write that
     * {@link #keepNoAnswer() keeps no answer} runs every time it comes.
     */
    public final boolean keepsAnswer() {
        return method.isWrite() && keepsAnswer;
    }

    /** The name of the action: the simple name of the class the contract is declared in ({@code ProductQuery}). */
    public final String actionName() {
        var owner = getClass().getEnclosingClass();
        return owner != null ? owner.getSimpleName() : getClass().getSimpleName();
    }

    /**
     * Whether its implementation may answer {@code error}: one it declares, or one of {@link Api.Error} that is not
     * {@link Api.Error#isDeclaredByTheAction() declared by the action}.
     */
    public final boolean declares(ApiError error) {
        return errors.contains(error) || error instanceof Api.Error common && !common.isDeclaredByTheAction();
    }

    /** The declared failure, or the one of {@link Api.Error}, with {@code code}; {@code null} for none. */
    public final ApiError error(String code) {
        for (var item : errors) {
            if (item.code().equals(code)) {
                return item;
            }
        }
        for (var item : Api.Error.values()) {
            if (item.code().equals(code)) {
                return item;
            }
        }
        return null;
    }

    /** The route's variables, in order. */
    public final List<String> routeVariables() {
        var names = new ArrayList<String>();
        var matcher = VARIABLE.matcher(route);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    /**
     * Fails when the contract is not sound: a route that is not {@code /segment[/segment...]}, route variables that are
     * not its path parameters, a {@code GET} with a body, an error declared twice. The server checks each contract at
     * start, and a client before its first call.
     *
     * @throws IllegalStateException naming what is wrong
     */
    public final void validate() {
        if (validated) {
            return;
        }
        if (!ROUTE.matcher(route).matches()) {
            throw new IllegalStateException(this + ": a route is /segment[/segment...], a segment of letters, digits, "
                    + "- and _, or {name}");
        }
        var pathNames = new ArrayList<String>();
        for (var param : params) {
            if (param.location() == ActionParam.Location.PATH) {
                pathNames.add(param.name());
            }
        }
        var variables = new ArrayList<>(routeVariables());
        Collections.sort(variables);
        Collections.sort(pathNames);
        if (!variables.equals(pathNames)) {
            throw new IllegalStateException(this + ": the route's variables " + variables
                    + " are not its path parameters " + pathNames);
        }
        if (method == HttpMethod.GET && body != null) {
            throw new IllegalStateException(this + ": a GET has no body");
        }
        var codes = new HashSet<String>();
        for (var error : errors) {
            if (!codes.add(error.code())) {
                throw new IllegalStateException(this + " declares " + error.code() + " twice");
            }
        }
        validated = true;
    }

    /** {@code GET /products/{productId}}, for messages. */
    @Override
    public String toString() {
        return method + " " + route;
    }

}
