package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.junit.Test;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.domain.exception.AccessDeniedException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.exception.NotFoundException;
import br.com.wdc.framework.domain.exception.OfflineException;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * What a failure of an implementation tells the caller: the domain's translated into the item of {@code Api.Error} it
 * means, with the item's own text (but for a refused request, whose detail says what to fix); the database out of
 * reach as {@code api.UNAVAILABLE}; and {@code api.FORBIDDEN}, {@code api.NOT_FOUND} and
 * {@code api.TOO_MANY_REQUESTS} only from an action that declares them.
 */
public class ApiFailuresTest {

    private static final String SECRET = "user 42 is not in the table EN_USER";

    private volatile RuntimeException failure;
    private volatile RuntimeException tokenFailure;

    private final ApiRegistry registry = new ApiRegistry(() -> null, token -> {
        if (tokenFailure != null) {
            throw tokenFailure;
        }
        return user();
    })
            .register(Declaring.CONTRACT, Throwing::new)
            .register(Plain.CONTRACT, Throwing::new)
            .requireExactly(List.of(Declaring.CONTRACT, Plain.CONTRACT));

    /** Throws the failure the test chose, whatever the action. */
    private final class Throwing<A, B> implements ApiCall<A, B> {

        Throwing(ApiContext context) {
            // nothing of the call to keep
        }

        @Override
        public B run(A action) {
            throw failure;
        }
    }

    private ApiException failureOf(ActionContract<?, ?, ?> contract, RuntimeException thrown) {
        failure = thrown;
        var action = contract == Declaring.CONTRACT ? new Declaring() : (Object) new Plain();
        return assertThrows(ApiException.class, () -> registry.invoker()
                .invoke(contract, action, user(), null));
    }

    // :: The domain's failures, with the item's text

    @Test
    public void aNotFound_isApiNotFound_withItsOwnText() {
        var e = failureOf(Declaring.CONTRACT, new NotFoundException(SECRET));
        assertSame(Api.Error.NOT_FOUND, e.error());
        assertEquals(Api.Error.NOT_FOUND.message(), e.getMessage());
    }

    @Test
    public void aTooManyRequests_isApiTooManyRequests_withTheSecondsToWait() {
        var e = failureOf(Declaring.CONTRACT, new TooManyRequestsException(SECRET, 12L));
        assertSame(Api.Error.TOO_MANY_REQUESTS, e.error());
        assertEquals(Api.Error.TOO_MANY_REQUESTS.message(), e.getMessage());
        assertEquals(Map.of("seconds", "12"), e.params());

        var noWait = failureOf(Declaring.CONTRACT, new TooManyRequestsException(SECRET));
        assertEquals(Map.of(), noWait.params());
    }

    @Test
    public void anAccessDenied_isApiForbidden_withItsOwnText() {
        var e = failureOf(Declaring.CONTRACT, new AccessDeniedException(SECRET));
        assertSame(Api.Error.FORBIDDEN, e.error());
        assertEquals(Api.Error.FORBIDDEN.message(), e.getMessage());
    }

    @Test
    public void aRefusedRequest_keepsItsDetail_onAnyAction() {
        var e = failureOf(Plain.CONTRACT, new InvalidRequestException("The price must be more than zero"));
        assertSame(Api.Error.INVALID_INPUT, e.error());
        assertEquals("it tells the caller what to fix", "The price must be more than zero", e.getMessage());
    }

    // :: What only an action that declares it answers

    @Test
    public void whatTheActionDoesNotDeclare_isTheServersMistake_afterTheTranslation() {
        for (var thrown : List.<RuntimeException>of(new NotFoundException(SECRET),
                new TooManyRequestsException(SECRET, 3L), new AccessDeniedException(SECRET),
                new ApiException(Api.Error.FORBIDDEN), new ApiException(Api.Error.NOT_FOUND),
                new ApiException(Api.Error.TOO_MANY_REQUESTS))) {
            var e = failureOf(Plain.CONTRACT, thrown);
            assertSame(thrown.toString(), Api.Error.INTERNAL, e.error());
            assertEquals(Api.Error.INTERNAL.message(), e.getMessage());
        }
    }

    @Test
    public void theOtherCommonFailures_anyActionMayAnswer() {
        for (var common : List.of(Api.Error.SESSION_EXPIRED, Api.Error.INVALID_INPUT, Api.Error.UNAVAILABLE,
                Api.Error.INTERNAL)) {
            assertSame(common, failureOf(Plain.CONTRACT, new ApiException(common)).error());
        }
    }

    // :: The data out of reach

    @Test
    public void theDatabaseOutOfReach_isUnavailable() {
        for (var thrown : List.<RuntimeException>of(new OfflineException(new java.io.IOException("down")),
                new RuntimeException(new SQLTransientConnectionException("pool timed out")),
                new RuntimeException(new SQLException("connection lost", "08006")),
                new RuntimeException(new SQLException("shutting down", "57P01")))) {
            var e = failureOf(Plain.CONTRACT, thrown);
            assertSame(thrown.toString(), Api.Error.UNAVAILABLE, e.error());
            assertEquals(Api.Error.UNAVAILABLE.message(), e.getMessage());
        }
    }

    @Test
    public void whatIsNotTheDatabase_staysTheServersMistake() {
        for (var thrown : List.<RuntimeException>of(new RuntimeException(new ConnectException("refused")),
                new RuntimeException(new SQLException("protocol", "08P01")), new IllegalStateException(SECRET))) {
            var e = failureOf(Plain.CONTRACT, thrown);
            assertSame(thrown.toString(), Api.Error.INTERNAL, e.error());
            assertEquals(Api.Error.INTERNAL.message(), e.getMessage());
        }
    }

    @Test
    public void theBearerScheme_isReadWhateverItsCase() {
        tokenFailure = new RuntimeException(new SQLNonTransientConnectionException("refused"));
        var dispatcher = new ApiDispatcher(registry);
        for (var scheme : new String[] { "Bearer", "bearer", "BEARER" }) {
            Function<String, String> header = name -> name.equals("Authorization") ? scheme + " token" : null;
            var answer = dispatcher.dispatch(new ApiRequest("GET", "/plain", Map.of(), header, new byte[0],
                    "10.0.0.1"));
            assertEquals(scheme + ": the token was resolved", 503, answer.status());
        }
    }

    @Test
    public void theTokensResolution_goesThroughTheSameTranslation() {
        tokenFailure = new RuntimeException(new SQLNonTransientConnectionException("refused"));
        assertSame(Api.Error.UNAVAILABLE, assertThrows(ApiException.class, () -> registry.invoker()
                .callerOf("token"))
                .error());

        var dispatcher = new ApiDispatcher(registry);
        Function<String, String> header = name -> name.equals("Authorization") ? "Bearer token" : null;
        var answer = dispatcher.dispatch(new ApiRequest("GET", "/plain", Map.of(), header, new byte[0], "10.0.0.1"));
        assertEquals(503, answer.status());
        var body = new String(answer.body(), StandardCharsets.UTF_8);
        assertTrue(body, body.contains("\"api.UNAVAILABLE\""));

        tokenFailure = new IllegalStateException(SECRET);
        assertSame(Api.Error.INTERNAL, assertThrows(ApiException.class, () -> registry.invoker()
                .callerOf("token"))
                .error());
    }

    // :: Support

    /** An action that declares the three. */
    private static final class Declaring implements ApiAction<Declaring.Outcome> {

        record Outcome(Long id) {
        }

        static final ActionContract<Declaring, Long, Outcome> CONTRACT = new Contract(HttpMethod.GET, "/declaring",
                Api.Error.FORBIDDEN, Api.Error.NOT_FOUND, Api.Error.TOO_MANY_REQUESTS);

        @Override
        public ActionContract<?, ?, Outcome> contract() {
            return CONTRACT;
        }

        private static final class Contract extends ActionContract<Declaring, Long, Outcome> {

            Contract(HttpMethod method, String route, ApiError... errors) {
                super(method, route, "item", "Declares the three", ActionAnswer.of(Codecs.LONG, Long.class), errors);
            }

            @Override
            protected void write(ActionRequest request, Declaring action) {
                // nothing to send
            }

            @Override
            protected Declaring read(ActionRequest request) {
                return new Declaring();
            }

            @Override
            protected Outcome outcome(ApiReply<Long> reply) {
                return new Outcome(reply.body());
            }
        }
    }

    /** An action that declares none. */
    private static final class Plain implements ApiAction<Plain.Outcome> {

        record Outcome(Long id) {
        }

        static final ActionContract<Plain, Long, Outcome> CONTRACT = new ActionContract<>(HttpMethod.GET, "/plain",
                "item", "Declares none", ActionAnswer.of(Codecs.LONG, Long.class)) {

            @Override
            protected void write(ActionRequest request, Plain action) {
                // nothing to send
            }

            @Override
            protected Plain read(ActionRequest request) {
                return new Plain();
            }

            @Override
            protected Outcome outcome(ApiReply<Long> reply) {
                return new Outcome(reply.body());
            }
        };

        @Override
        public ActionContract<?, ?, Outcome> contract() {
            return CONTRACT;
        }
    }

    private static SecurityContext user() {
        return new SecurityContext() {
            @Override
            public Long userId() {
                return 1L;
            }

            @Override
            public String userName() {
                return "jdoe";
            }

            @Override
            public Set<String> roles() {
                return Set.of("CUSTOMER");
            }
        };
    }

}
