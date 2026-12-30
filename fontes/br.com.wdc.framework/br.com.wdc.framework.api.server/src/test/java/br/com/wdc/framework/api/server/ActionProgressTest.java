package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTransport;
import br.com.wdc.framework.api.HttpActionRunner;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.SessionTransport;
import br.com.wdc.framework.api.server.sample.ItemImport;
import br.com.wdc.framework.api.server.sample.PublicCount;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.concurrent.ThreadScheduledExecutor;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * An action that reports how far it got: its reports reach the caller in the same process, through the codecs, and
 * over REST as a task the runner follows; the caller that no longer wants the answer tells the implementation.
 */
public class ActionProgressTest {

    private static final String TOKEN = "token-1";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger rowsDone = new AtomicInteger();
    /** How many looks at a task the transport refuses for a while ({@code 503}) before it lets them through. */
    private final AtomicInteger refusedLooks = new AtomicInteger();
    /** What a server under a context puts before the API's routes in its {@code Location}. */
    private volatile String locationBase = "";
    /** Whether the implementation waits for {@link #gate} before each row. */
    private volatile boolean gated;
    private final LinkedBlockingQueue<Boolean> gate = new LinkedBlockingQueue<>();
    /** What the implementation saw of {@code wanted()} when it stopped. */
    private final AtomicBoolean stoppedUnwanted = new AtomicBoolean();
    private volatile Set<String> validTokens = Set.of(TOKEN);

    private ThreadScheduledExecutor scheduler;
    private ApiRegistry registry;
    private ApiTasks tasks;
    private ApiDispatcher dispatcher;

    @Before
    public void setUp() {
        scheduler = ThreadScheduledExecutor.ofVirtualThreads("ActionProgressTest");
        registry = new ApiRegistry(this::transactions, token -> validTokens.contains(token) ? user() : null)
                .register(ItemImport.CONTRACT, context -> action -> {
                    var progress = context.progress(action);
                    var total = action.rows();
                    for (var row = 1; row <= total; row++) {
                        if (gated) {
                            awaitGate();
                        }
                        if (!progress.wanted()) {
                            stoppedUnwanted.set(true);
                            throw new ApiException(Api.Error.UNAVAILABLE);
                        }
                        rowsDone.incrementAndGet();
                        progress.report(new ItemImport.Done(row, total));
                    }
                    return (long) total;
                });
        registry.requireExactly(List.of(ItemImport.CONTRACT));
        tasks = new ApiTasks(scheduler, Duration.ofMillis(200));
        dispatcher = new ApiDispatcher(registry, new IdempotentWrites(), tasks);
    }

    @After
    public void tearDown() {
        tasks.close();
        scheduler.close();
    }

    // :: In the same process

    @Test
    public void inTheSameProcess_theReportsComeInOrder() {
        var reports = new ArrayList<ItemImport.Done>();
        var outcome = local(false).run(new ItemImport()
                .withRows(3), reports::add);
        assertEquals(3L, (long) outcome.imported());
        assertEquals(List.of(new ItemImport.Done(1, 3), new ItemImport.Done(2, 3), new ItemImport.Done(3, 3)),
                reports);
    }

    @Test
    public void throughTheCodecs_eachReportIsACopy() {
        var reports = new ArrayList<ItemImport.Done>();
        var seen = new ArrayList<ItemImport.Done>();
        registry = new ApiRegistry(this::transactions, token -> user())
                .register(ItemImport.CONTRACT, context -> action -> {
                    var done = new ItemImport.Done(1, 1);
                    seen.add(done);
                    context.progress(action).report(done);
                    return 1L;
                });
        registry.requireExactly(List.of(ItemImport.CONTRACT));
        local(true).run(new ItemImport()
                .withRows(1), reports::add);
        assertEquals(seen, reports);
        assertNotSame("it went through the codec of a report", seen.get(0), reports.get(0));
    }

    @Test
    public void runWithoutASink_answersAsAnyAction() {
        assertEquals(2L, (long) local(false).run(new ItemImport()
                .withRows(2))
                .imported());
    }

    @Test
    public void inTheSameProcess_aSinkNoLongerWanted_tellsTheImplementation() {
        var failure = assertThrows(ApiException.class, () -> local(false).run(new ItemImport()
                .withRows(3), sink(done -> {
                }, () -> false)));
        assertSame(Api.Error.UNAVAILABLE, failure.error());
        assertTrue(stoppedUnwanted.get());
        assertEquals(0, rowsDone.get());
    }

    // :: Over REST

    @Test
    public void overRest_theRunnerFollowsTheTask() throws Exception {
        gated = true;
        var reports = new LinkedBlockingQueue<ItemImport.Done>();
        var runner = rest();
        var answer = new LinkedBlockingQueue<Object>();
        Thread.ofVirtual().start(() -> {
            try {
                answer.add(runner.run(new ItemImport()
                        .withRows(3), reports::add));
            } catch (RuntimeException failure) {
                answer.add(failure);
            }
        });
        for (var row = 1; row <= 2; row++) {
            gate.add(true);
            assertEquals(new ItemImport.Done(row, 3), reports.poll(5, TimeUnit.SECONDS));
        }
        // the last row's report and the answer come together: the runner gives the answer
        gate.add(true);
        var outcome = (ItemImport.Outcome) answer.poll(5, TimeUnit.SECONDS);
        assertNotNull(outcome);
        assertEquals(3L, (long) outcome.imported());
        assertTrue("no report is handed twice", reports.stream()
                .noneMatch(done -> done.rows() < 3));
        assertTrue("it asked for a task", requests.get(0).contains(Api.RESPOND_ASYNC));
        assertTrue("then followed it", requests.get(1).startsWith("GET " + Api.TASKS_ROUTE + "/"));
    }

    @Test
    public void overRest_theRunnerFollowsTheLocation_fromWhereTheTasksRouteBegins() {
        // a server under a context names it in its Location; the transport already puts it before every call
        locationBase = "/shop/api";
        var outcome = rest().run(new ItemImport()
                .withRows(2), done -> {});
        assertEquals(2L, (long) outcome.imported());
        assertTrue(requests.toString(), requests.stream()
                .skip(1)
                .allMatch(request -> request.startsWith("GET " + Api.TASKS_ROUTE + "/")));
    }

    @Test
    public void overRest_aSinkNoLongerWanted_stopsTheTask() throws Exception {
        gated = true;
        var wanted = new AtomicBoolean(true);
        var runner = rest();
        var answer = new LinkedBlockingQueue<Object>();
        Thread.ofVirtual().start(() -> {
            try {
                answer.add(runner.run(new ItemImport()
                        .withRows(3), sink(done -> wanted.set(false), wanted::get)));
            } catch (RuntimeException failure) {
                answer.add(failure);
            }
        });
        gate.add(true);
        assertTrue(answer.poll(5, TimeUnit.SECONDS) instanceof CancellationException);
        assertTrue("it told the server", requests.stream()
                .anyMatch(request -> request.startsWith("DELETE " + Api.TASKS_ROUTE + "/")));
        gate.add(true);
        waitUntil(stoppedUnwanted::get);
        assertEquals("the implementation stopped at the next row", 1, rowsDone.get());
    }

    @Test
    public void overRest_aSinkNobodyListensTo_asksForNoTask() {
        var outcome = rest().run(new ItemImport()
                .withRows(2), ProgressSink.none());
        assertEquals(2L, (long) outcome.imported());
        assertEquals(1, requests.size());
        assertFalse("no task asked for", requests.get(0)
                .contains(Api.RESPOND_ASYNC));
    }

    @Test
    public void overRest_aLookRefusedForAWhile_isAskedAgain() {
        refusedLooks.set(2);
        var outcome = rest().run(new ItemImport()
                .withRows(1), done -> {
                });
        assertEquals(1L, (long) outcome.imported());
        assertTrue("it looked again after the refusals", requests.stream()
                .filter(request -> request.startsWith("GET " + Api.TASKS_ROUTE + "/"))
                .count() >= 3);
        assertTrue("it got the answer: nothing to forget", requests.stream()
                .noneMatch(request -> request.startsWith("DELETE ")));
    }

    @Test
    public void overRest_aRunnerThatStopsWithoutTheAnswer_forgetsTheTask() {
        refusedLooks.set(HttpActionRunner.RETRIES + 10);
        var failure = assertThrows(ApiException.class, () -> rest().run(new ItemImport()
                .withRows(1), done -> {
                }));
        assertSame(Api.Error.UNAVAILABLE, failure.error());
        assertTrue("it told the server", requests.stream()
                .anyMatch(request -> request.startsWith("DELETE " + Api.TASKS_ROUTE + "/")));
    }

    @Test
    public void overRest_withoutThePreference_itAnswersWhenDone() {
        var answer = dispatch("POST", "/items/import?rows=2", Map.of());
        assertEquals(200, answer.status());
        assertEquals("2", text(answer));
    }

    @Test
    public void overRest_theTaskIsItsOwners() throws Exception {
        gated = true;
        var started = dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC));
        assertEquals(202, started.status());
        assertEquals(Api.RESPOND_ASYNC, started.headers().get("Preference-Applied"));
        var location = started.headers().get("Location");
        assertTrue(location, location.startsWith(Api.TASKS_ROUTE + "/"));
        assertTrue(text(started), text(started).contains("\"progress\":null"));

        assertEquals("another client of the same user does not see it", 404,
                dispatch("GET", location, Map.of(Api.CLIENT_ID_HEADER, "client-2")).status());
        assertEquals(202, dispatch("GET", location, Map.of()).status());

        gate.add(true);
        waitUntil(() -> dispatch("GET", location, Map.of()).status() == 200);
        assertEquals("1", text(dispatch("GET", location, Map.of())));
        assertEquals("the answer is kept: asked again, it comes again", 200,
                dispatch("GET", location, Map.of()).status());
        waitUntil(() -> dispatch("GET", location, Map.of()).status() == 404);
    }

    @Test
    public void overRest_aTokenNoLongerValid_isRefusedAsExpired() {
        gated = true;
        var location = dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                .headers()
                .get("Location");
        validTokens = Set.of();
        assertEquals(401, dispatch("GET", location, Map.of()).status());
        validTokens = Set.of(TOKEN);
        gate.add(true);
    }

    @Test
    public void overRest_aUserHoldsAtMostSomeTasks_whateverClientIdsItGives() {
        gated = true;
        for (var i = 0; i < ApiTasks.KEPT_PER_USER; i++) {
            assertEquals(202, dispatch("POST", "/items/import?rows=1",
                    Map.of(Api.PREFER_HEADER, "wait=5, " + Api.RESPOND_ASYNC, Api.CLIENT_ID_HEADER, "client-" + i))
                    .status());
        }
        var refused = dispatch("POST", "/items/import?rows=1",
                Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC, Api.CLIENT_ID_HEADER, "client-new"));
        assertEquals(429, refused.status());
        for (var i = 0; i < ApiTasks.KEPT_PER_USER; i++) {
            gate.add(true);
        }
    }

    @Test
    public void overRest_aTaskDoneCountsUntilItsAnswerIsRead() {
        var locations = new ArrayList<String>();
        for (var i = 0; i < ApiTasks.KEPT_PER_USER; i++) {
            locations.add(dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                    .headers()
                    .get("Location"));
        }
        waitUntil(() -> dispatch("GET", locations.get(0), Map.of()).status() == 200);
        // the first was read just now; the others are done and not read
        assertEquals(202, dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                .status());
        assertEquals("one more than the quota, with answers not read", 429,
                dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC)).status());
    }

    @Test
    public void overRest_aTaskPastItsTime_countsForNoOne_beforeTheSweepDropsIt() throws InterruptedException {
        useTasks(new ApiTasks(scheduler, Duration.ofMillis(100), Duration.ofHours(1), ApiTasks.MAX_TASKS));
        var locations = new ArrayList<String>();
        for (var i = 0; i < ApiTasks.KEPT_PER_USER; i++) {
            locations.add(dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                    .headers()
                    .get("Location"));
        }
        waitUntil(() -> rowsDone.get() == ApiTasks.KEPT_PER_USER);
        Thread.sleep(200);
        assertEquals("the four answers are past their time, not read", 202,
                dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC)).status());
        assertEquals("one past its time is no longer kept", 404, dispatch("GET", locations.get(0), Map.of()).status());
    }

    @Test
    public void overRest_theInstanceFull_dropsTheTasksReadFirst_thenRefuses() {
        useTasks(new ApiTasks(scheduler, Duration.ofMinutes(1), Duration.ofHours(1), 2));
        for (var i = 0; i < 2; i++) {
            var location = dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                    .headers()
                    .get("Location");
            waitUntil(() -> dispatch("GET", location, Map.of()).status() == 200);
        }
        assertEquals(2, tasks.size());
        gated = true;
        for (var i = 0; i < 2; i++) {
            assertEquals("a task read makes room", 202,
                    dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC)).status());
        }
        assertEquals("two running, none to drop", 429,
                dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC)).status());
        gate.add(true);
        gate.add(true);
    }

    private void useTasks(ApiTasks other) {
        tasks.close();
        tasks = other;
        dispatcher = new ApiDispatcher(registry, new IdempotentWrites(), tasks);
    }

    @Test
    public void overRest_aPublicActionsTask_isItsClients_whateverTokenFollowsIt() {
        var publicRegistry = new ApiRegistry(this::transactions, token -> validTokens.contains(token) ? user() : null)
                .register(PublicCount.CONTRACT, context -> action -> {
                    context.progress(action)
                            .report(new ItemImport.Done(1, 1));
                    return 1L;
                });
        publicRegistry.requireExactly(List.of(PublicCount.CONTRACT));
        var publicDispatcher = new ApiDispatcher(publicRegistry, new IdempotentWrites(), tasks);
        var location = publicDispatcher.dispatch(request("POST", "/count", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC)))
                .headers()
                .get("Location");
        assertNotNull(location);
        validTokens = Set.of();
        waitUntil(() -> publicDispatcher.dispatch(request("GET", location, Map.of())).status() == 200);
        assertEquals("another client does not see it", 404, publicDispatcher.dispatch(request("GET", location,
                Map.of(Api.CLIENT_ID_HEADER, "client-2"))).status());
    }

    @Test
    public void overRest_onceClosed_aTaskIsRefused_andOneRunningIsNoLongerWanted() {
        gated = true;
        assertEquals(202, dispatch("POST", "/items/import?rows=2", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                .status());
        var closing = Thread.ofVirtual()
                .start(tasks::close);
        // the close waits for the task: it was told before it waits
        waitUntil(() -> closing.getState() == Thread.State.TIMED_WAITING);
        gate.add(true);
        try {
            closing.join(10_000);
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                    .interrupt();
        }
        assertTrue("the implementation saw it was no longer wanted", stoppedUnwanted.get());
        assertEquals(503, dispatch("POST", "/items/import?rows=1", Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC))
                .status());
    }

    @Test
    public void overRest_aWriteSentAgain_getsTheSameTask() {
        gated = true;
        var headers = Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC, Api.REQUEST_ID_HEADER, "request-1");
        var first = dispatch("POST", "/items/import?rows=1", headers);
        var again = dispatch("POST", "/items/import?rows=1", headers);
        assertEquals(first.headers().get("Location"), again.headers().get("Location"));
        gate.add(true);
    }

    @Test
    public void overRest_aTaskOnlyGetsAndDeletes() {
        var refused = dispatch("PUT", Api.TASKS_ROUTE + "/x", Map.of());
        assertEquals(405, refused.status());
        assertEquals("DELETE, GET", refused.headers().get("Allow"));
        assertEquals(404, dispatch("GET", Api.TASKS_ROUTE + "/unknown", Map.of()).status());
    }

    @Test
    public void aDispatcherWithoutTasks_answersWhenDone() {
        var plain = new ApiDispatcher(registry);
        var answer = plain.dispatch(request("POST", "/items/import?rows=2",
                Map.of(Api.PREFER_HEADER, Api.RESPOND_ASYNC)));
        assertEquals(200, answer.status());
        assertEquals(404, plain.dispatch(request("GET", Api.TASKS_ROUTE + "/x", Map.of())).status());
    }

    // :: The registry

    @Test
    public void theRegistry_refusesAReportingActionWithoutReports_andARouteUnderTheTasks() {
        var silent = new ApiRegistry(this::transactions, token -> user())
                .register(Silent.CONTRACT, context -> action -> null);
        var refused = assertThrows(IllegalStateException.class, () -> silent.requireExactly(List.of(
                Silent.CONTRACT)));
        assertTrue(refused.getMessage(), refused.getMessage().contains("ApiAction.Reporting"));
        assertTrue(refused.getMessage(), refused.getMessage().contains("A route under " + Api.TASKS_ROUTE));
    }

    /** An action that reports, whose contract declares no reports, at a route under the tasks. */
    static final class Silent implements ApiAction.Reporting<Void, Integer> {

        static final Contract CONTRACT = new Contract();

        @Override
        public Contract contract() {
            return CONTRACT;
        }

        static final class Contract extends ActionContract<Silent, Void, Void> {

            Contract() {
                super(HttpMethod.POST, "/tasks/silent", "silent", "Says nothing", ActionAnswer.none());
            }

            @Override
            protected void write(ActionRequest request, Silent action) {
            }

            @Override
            protected Silent read(ActionRequest request) {
                return new Silent();
            }

            @Override
            protected Void outcome(ApiReply<Void> reply) {
                return null;
            }
        }
    }

    // :: Support

    private void awaitGate() {
        try {
            gate.take();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private LocalActionRunner local(boolean throughCodecs) {
        return new LocalActionRunner(registry.invoker(), ApiSession.bearer(TOKEN), throughCodecs);
    }

    private HttpActionRunner rest() {
        return new HttpActionRunner(new SessionTransport(new InMemoryTransport(), ApiSession.bearer(TOKEN),
                "client-1"))
                .pollingEvery(Duration.ofMillis(5));
    }

    private static <P> ProgressSink<P> sink(java.util.function.Consumer<P> report, BooleanSupplier wanted) {
        return new ProgressSink<>() {
            @Override
            public void report(P value) {
                report.accept(value);
            }

            @Override
            public boolean wanted() {
                return wanted.getAsBoolean();
            }
        };
    }

    private ApiResponse dispatch(String method, String path, Map<String, String> headers) {
        return dispatcher.dispatch(request(method, path, headers));
    }

    private static ApiRequest request(String method, String path, Map<String, String> headers) {
        var all = new LinkedHashMap<String, String>();
        all.put("Authorization", "Bearer " + TOKEN);
        all.put(Api.CLIENT_ID_HEADER, "client-1");
        all.putAll(headers);
        var cut = path.indexOf('?');
        var query = new LinkedHashMap<String, List<String>>();
        if (cut >= 0) {
            for (var pair : path.substring(cut + 1).split("&")) {
                var eq = pair.indexOf('=');
                query.computeIfAbsent(pair.substring(0, eq), n -> new ArrayList<>()).add(pair.substring(eq + 1));
            }
        }
        return new ApiRequest(method, cut >= 0 ? path.substring(0, cut) : path, query, all::get, new byte[0],
                "127.0.0.1");
    }

    private static String text(ApiResponse answer) {
        return new String(answer.body(), StandardCharsets.UTF_8);
    }

    private static void waitUntil(BooleanSupplier condition) {
        var until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > until) {
                throw new AssertionError("it did not happen");
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
    }

    /** Hands each request to the dispatcher in memory, noting its method, path and preference. */
    private final class InMemoryTransport implements ApiTransport {

        @Override
        public Response send(String method, String path, Map<String, String> headers, byte[] body) {
            requests.add(method + " " + path + (headers.containsKey(Api.PREFER_HEADER)
                    ? " " + headers.get(Api.PREFER_HEADER)
                    : ""));
            if (method.equals("GET") && path.startsWith(Api.TASKS_ROUTE + "/") && refusedLooks.getAndDecrement() > 0) {
                return new Response(503, "application/json", "{}".getBytes(StandardCharsets.UTF_8),
                        Map.of("Retry-After", "0"));
            }
            var cut = path.indexOf('?');
            var query = new LinkedHashMap<String, List<String>>();
            if (cut >= 0) {
                for (var pair : path.substring(cut + 1).split("&")) {
                    var eq = pair.indexOf('=');
                    query.computeIfAbsent(pair.substring(0, eq), n -> new ArrayList<>()).add(pair.substring(eq + 1));
                }
            }
            var answer = dispatcher.dispatch(new ApiRequest(method, cut >= 0 ? path.substring(0, cut) : path, query,
                    headers::get, body == null ? new byte[0] : body, "127.0.0.1"));
            var answerHeaders = new LinkedHashMap<String, String>(answer.headers());
            answerHeaders.computeIfPresent("Location", (name, location) -> locationBase + location);
            return new Response(answer.status(), answer.contentType(), answer.body(), answerHeaders);
        }
    }

    private TransactionService transactions() {
        return (TransactionService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { TransactionService.class }, (proxy, method, args) -> {
                    if (!method.getName().equals("requiredCall")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    @SuppressWarnings("unchecked")
                    var work = (Function<Object, Object>) args[0];
                    return work.apply(null);
                });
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
