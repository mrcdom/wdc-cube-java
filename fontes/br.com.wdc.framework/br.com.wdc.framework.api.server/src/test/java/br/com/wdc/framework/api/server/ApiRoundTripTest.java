package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpActionRunner;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.SessionTransport;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTransport;
import br.com.wdc.framework.api.server.sample.Item;
import br.com.wdc.framework.api.server.sample.ItemCreate;
import br.com.wdc.framework.api.server.sample.ItemDelete;
import br.com.wdc.framework.api.server.sample.ItemError;
import br.com.wdc.framework.api.server.sample.ItemImageQuery;
import br.com.wdc.framework.api.server.sample.ItemQuery;
import br.com.wdc.framework.api.server.sample.ItemSearch;
import br.com.wdc.framework.commons.lang.SortTerm;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.domain.exception.OfflineException;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * A sample contract called each way — over REST, through a transport that hands the request to the dispatcher in
 * memory; in the same process; and in the same process through the codecs — must answer the same.
 */
public class ApiRoundTripTest {

    private static final String TOKEN = "token-1";

    private final Map<Long, Item> items = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final AtomicInteger creates = new AtomicInteger();
    private final AtomicBoolean inTransaction = new AtomicBoolean();
    private final List<String> transactionsOpened = new ArrayList<>();
    private volatile Set<String> validTokens = Set.of(TOKEN);
    private volatile boolean databaseDown;

    private ApiRegistry registry;
    private ApiDispatcher dispatcher;
    /** The context the last call of {@link ItemQuery} or {@link ItemImageQuery} ran with. */
    private volatile ApiContext lastContext;

    @Before
    public void setUp() {
        registry = new ApiRegistry(this::transactions, this::resolve)
                .register(ItemQuery.CONTRACT, context -> action -> {
                    lastContext = context;
                    if (action.itemId() == 7L) {
                        throw new ApiException(ItemError.DUPLICATE); // a failure ItemQuery does not declare
                    }
                    var item = items.get(action.itemId());
                    if (item == null) {
                        throw new ApiException(ItemError.NOT_FOUND);
                    }
                    context.header(ItemQuery.SOURCE_HEADER, "memory");
                    return item;
                })
                .register(ItemSearch.CONTRACT, context -> action -> items.values()
                        .stream()
                        .filter(i -> action.name() == null || i.name().contains(action.name()))
                        .filter(i -> i.tags().containsAll(action.tag()))
                        .sorted(orderOf(action.sort()))
                        .limit(action.limit() == null ? Long.MAX_VALUE : action.limit())
                        .toList())
                .register(ItemCreate.CONTRACT, context -> action -> {
                    assertTrue("a write runs in a transaction", inTransaction.get());
                    creates.incrementAndGet();
                    if (items.values().stream().anyMatch(i -> i.name().equals(action.item().name()))) {
                        throw new ApiException(ItemError.DUPLICATE, Map.of("name", action.item().name()));
                    }
                    var id = ids.incrementAndGet();
                    items.put(id, new Item(id, action.item().name(), action.item().tags()));
                    return id;
                })
                .register(ItemDelete.CONTRACT, context -> action -> {
                    if (action.itemId() == 13L) {
                        throw new IllegalStateException("boom");
                    }
                    items.remove(action.itemId());
                    return null;
                })
                .register(ItemImageQuery.CONTRACT, context -> action -> {
                    lastContext = context;
                    assertNull("a public action called without a session has no user", context.user());
                    return ("image-" + action.itemId()).getBytes(StandardCharsets.UTF_8);
                });
        registry.requireExactly(ALL);
        dispatcher = new ApiDispatcher(registry);
    }

    private static final List<ActionContract<?, ?, ?>> ALL = List.of(ItemQuery.CONTRACT, ItemSearch.CONTRACT,
            ItemCreate.CONTRACT, ItemDelete.CONTRACT, ItemImageQuery.CONTRACT);

    private ActionRunner rest(ApiSession session) {
        return new HttpActionRunner(new SessionTransport(new InMemoryTransport(), session, "client-1"));
    }

    private ActionRunner local(ApiSession session) {
        return new LocalActionRunner(registry.invoker(), session);
    }

    private ActionRunner throughCodecs(ApiSession session) {
        return new LocalActionRunner(registry.invoker(), session, true);
    }

    // :: Each way

    @Test
    public void overRest() {
        exercise(this::rest);
    }

    @Test
    public void inTheSameProcess() {
        exercise(this::local);
    }

    @Test
    public void inTheSameProcessThroughTheCodecs() {
        exercise(this::throughCodecs);
    }

    private void exercise(Function<ApiSession, ActionRunner> runnerOf) {
        var actions = runnerOf.apply(ApiSession.bearer(TOKEN));
        var anonymous = runnerOf.apply(ApiSession.ANONYMOUS);

        var id = actions.run(new ItemCreate()
                .withItem(new Item(null, "red pen", List.of("pen", "red"))))
                .itemId();
        actions.run(new ItemCreate()
                .withItem(new Item(null, "blue pen", List.of("pen"))));

        var read = actions.run(new ItemQuery()
                .withItemId(id));
        assertEquals("red pen", read.item()
                .name());
        assertEquals("a header of the implementation reaches the Outcome", "memory", read.source());
        assertTrue("the server's time is known", read.timing()
                .server()
                .toNanos() > 0);
        assertTrue("the call as a whole takes at least the server's time", read.timing()
                .total()
                .compareTo(read.timing()
                        .server()) >= 0);
        assertEquals(List.of("red pen"), actions.run(new ItemSearch()
                .withTag(List.of("pen", "red")))
                .items()
                .stream()
                .map(Item::name)
                .toList());
        assertEquals(1, actions.run(new ItemSearch()
                .withName("pen")
                .withLimit(1))
                .items()
                .size());
        var all = actions.run(new ItemSearch())
                .items()
                .stream()
                .map(Item::name)
                .sorted(Comparator.reverseOrder())
                .toList();
        assertEquals("the terms go and come back", all, actions.run(new ItemSearch()
                .withSort(List.of(SortTerm.desc(ItemSearch.ItemSort.NAME), SortTerm.asc(ItemSearch.ItemSort.ID))))
                .items()
                .stream()
                .map(Item::name)
                .toList());
        assertArrayEquals("image-7".getBytes(StandardCharsets.UTF_8), anonymous.run(new ItemImageQuery()
                .withItemId(7L))
                .image());

        try {
            actions.run(new ItemQuery()
                    .withItemId(999L));
            fail();
        } catch (ApiException e) {
            assertSame(ItemError.NOT_FOUND, e.error());
            assertEquals("item.NOT_FOUND", e.code());
        }
        try {
            actions.run(new ItemQuery()
                    .withItemId(7L));
            fail();
        } catch (ApiException e) {
            // the server's mistake: the client is told it as one, never as a failure it did not ask about
            assertSame(Api.Error.INTERNAL, e.error());
        }
        try {
            actions.run(new ItemCreate()
                    .withItem(new Item(null, "red pen", List.of())));
            fail();
        } catch (ApiException e) {
            assertSame(ItemError.DUPLICATE, e.error());
            assertEquals(Map.of("name", "red pen"), e.params());
        }
        try {
            anonymous.run(new ItemQuery()
                    .withItemId(id));
            fail();
        } catch (ApiException e) {
            assertSame(Api.Error.SESSION_EXPIRED, e.error());
        }
        try {
            actions.run(new ItemDelete()
                    .withItemId(13L));
            fail();
        } catch (ApiException e) {
            assertSame("anything unexpected is INTERNAL", Api.Error.INTERNAL, e.error());
        }

        try {
            actions.run(new ItemQuery());
            fail();
        } catch (ApiException e) {
            assertSame("a required value missing is refused by the contract", Api.Error.INVALID_INPUT, e.error());
        }

        assertNotNull("an answer without a body still has its timing", actions.run(new ItemDelete()
                .withItemId(id))
                .timing());
        assertFalse(items.containsKey(id));
        assertTrue(transactionsOpened.size() >= 4);
    }

    @Test
    public void aFailureTheClientDoesNotKnow_isTheServersMistake() {
        var session = ApiSession.bearer(TOKEN);
        ApiTransport unknownCode = (method, path, headers, body) -> new ApiTransport.Response(409, "application/json",
                "{\"code\":\"item.NEWER\",\"message\":\"A failure of a newer server.\"}".getBytes(StandardCharsets.UTF_8),
                Map.of());
        var e = assertThrows(ApiException.class, () -> over(unknownCode, session).run(new ItemQuery()
                .withItemId(1L)));
        assertSame(Api.Error.INTERNAL, e.error());
        assertTrue(e.getMessage(), e.getMessage()
                .contains("item.NEWER"));

        ApiTransport gateway = (method, path, headers, body) -> new ApiTransport.Response(502, "text/html",
                "<html>Bad Gateway</html>".getBytes(StandardCharsets.UTF_8), Map.of());
        e = assertThrows(ApiException.class, () -> over(gateway, session).run(new ItemQuery()
                .withItemId(1L)));
        assertSame(Api.Error.UNAVAILABLE, e.error());

        ApiTransport bare = (method, path, headers, body) -> new ApiTransport.Response(500, null, new byte[0], Map.of());
        e = assertThrows(ApiException.class, () -> over(bare, session).run(new ItemQuery()
                .withItemId(1L)));
        assertSame(Api.Error.INTERNAL, e.error());
    }

    /** A failure without a JSON body (a proxy's, or a limit outside the action) is read by its status. */
    @Test
    public void aFailureWithoutABody_isTheErrorOfItsStatus() {
        var session = ApiSession.bearer(TOKEN);
        ApiTransport limited = (method, path, headers, body) -> new ApiTransport.Response(429, "text/plain",
                "Slow down".getBytes(StandardCharsets.UTF_8), Map.of("retry-after", "7"));
        var e = assertThrows(ApiException.class, () -> over(limited, session).run(new ItemQuery()
                .withItemId(1L)));
        assertSame(Api.Error.TOO_MANY_REQUESTS, e.error());
        assertEquals("Slow down", e.getMessage());
        assertEquals("7", e.params()
                .get("seconds"));

        ApiTransport down = (method, path, headers, body) -> new ApiTransport.Response(503, null, new byte[0],
                Map.of());
        e = assertThrows(ApiException.class, () -> over(down, session).run(new ItemQuery()
                .withItemId(1L)));
        assertSame(Api.Error.UNAVAILABLE, e.error());
        assertEquals(Api.Error.UNAVAILABLE.message(), e.getMessage());

        ApiTransport tooLarge = (method, path, headers, body) -> new ApiTransport.Response(413, "text/plain",
                "Payload Too Large".getBytes(StandardCharsets.UTF_8), Map.of());
        e = assertThrows(ApiException.class, () -> over(tooLarge, session).run(new ItemQuery()
                .withItemId(1L)));
        assertSame("no error of its own: the server's mistake", Api.Error.INTERNAL, e.error());
    }

    @Test
    public void aSuccessWithoutTheBodyItDeclares_isRefused() {
        var session = ApiSession.bearer(TOKEN);
        ApiTransport empty = (method, path, headers, body) -> new ApiTransport.Response(204, null, new byte[0],
                Map.of());
        var refused = assertThrows(IllegalStateException.class, () -> over(empty, session).run(new ItemQuery()
                .withItemId(1L)));
        assertTrue(refused.getMessage(), refused.getMessage()
                .contains("GET /items/{itemId} (ItemQuery)"));

        // an optional answer reads an empty body as nothing
        var optional = new Maybe();
        assertNull(new HttpActionRunner(new SessionTransport(empty, session, "client-1")).run(optional)
                .item());
    }

    /** An action whose answer may be absent. */
    private static final class Maybe implements ApiAction<Maybe.Outcome> {

        record Outcome(Item item) {
        }

        static final ActionContract<Maybe, Item, Outcome> CONTRACT = new ActionContract<>(HttpMethod.GET, "/maybe",
                "item", "Maybe an item", ActionAnswer.optional(Item.CODEC, Item.class)) {

            @Override
            protected void write(ActionRequest request, Maybe action) {
                // nothing to send
            }

            @Override
            protected Maybe read(ActionRequest request) {
                return new Maybe();
            }

            @Override
            protected Outcome outcome(ApiReply<Item> reply) {
                return new Outcome(reply.body());
            }
        };

        @Override
        public ActionContract<?, ?, Outcome> contract() {
            return CONTRACT;
        }
    }

    // :: The client's language and time zone

    private void query(ActionRunner actions) {
        items.put(1L, new Item(1L, "x", List.of()));
        actions.run(new ItemQuery()
                .withItemId(1L));
    }

    private ActionRunner restTelling(ApiSession session, ClientLocale told) {
        return new HttpActionRunner(new InMemoryTransport(), session, () -> told);
    }

    @Test
    public void theClientsLanguageAndZone_reachTheContext_overRestAndLocally() {
        registry.invoker()
                .setLocales(ApiLocales.of("en-US", "pt-BR"));
        var told = new ClientLocale("pt-BR,pt;q=0.9,en;q=0.8", "America/Sao_Paulo");

        query(restTelling(ApiSession.bearer(TOKEN), told));
        assertEquals("pt-BR", lastContext.language());
        assertEquals(ZoneId.of("America/Sao_Paulo"), lastContext.zone());
        assertEquals("what the server made of it", new ClientLocale("pt-BR", "America/Sao_Paulo"),
                lastContext.locale());

        query(new LocalActionRunner(registry.invoker(), ApiSession.bearer(TOKEN), false, () -> null, () -> told));
        assertEquals("pt-BR", lastContext.language());
        assertEquals(ZoneId.of("America/Sao_Paulo"), lastContext.zone());
        assertEquals(LocalDate.now(ZoneId.of("America/Sao_Paulo")), lastContext.today());
    }

    @Test
    public void aLanguageTheServerDoesNotSpeak_isItsBaseOrTheDefault() {
        registry.invoker()
                .setLocales(ApiLocales.of("en-US", "pt-BR"));

        query(restTelling(ApiSession.bearer(TOKEN), new ClientLocale("pt-PT", null)));
        assertEquals("the base language", "pt-BR", lastContext.language());

        query(restTelling(ApiSession.bearer(TOKEN), new ClientLocale("fr-FR, de;q=0.5", null)));
        assertEquals("the server's default", "en-US", lastContext.language());
    }

    @Test
    public void withNothingTold_theServersDefaultsApply() {
        var zone = ZoneId.of("Asia/Tokyo");
        registry.invoker()
                .setLocales(ApiLocales.of("en-US", "pt-BR")
                        .withTimeZone(zone));

        query(rest(ApiSession.bearer(TOKEN)));
        assertEquals("en-US", lastContext.language());
        assertEquals(zone, lastContext.zone());

        query(restTelling(ApiSession.bearer(TOKEN), new ClientLocale(null, "Not/AZone")));
        assertEquals("a zone that is none", zone, lastContext.zone());
    }

    @Test
    public void aPublicCallWithoutASession_getsTheRequestsValues() {
        registry.invoker()
                .setLocales(ApiLocales.of("en-US", "pt-BR"));

        restTelling(ApiSession.ANONYMOUS, new ClientLocale("pt-BR", "Europe/Lisbon")).run(new ItemImageQuery()
                .withItemId(3L));
        assertNull(lastContext.user());
        assertEquals("pt-BR", lastContext.language());
        assertEquals(ZoneId.of("Europe/Lisbon"), lastContext.zone());
    }

    @Test
    public void aFixedClock_isTheContextsInTheClientsZone() {
        var instant = Instant.parse("2026-12-31T23:30:00Z");
        registry.invoker()
                .setLocales(ApiLocales.of("en-US")
                        .withClock(Clock.fixed(instant, ZoneOffset.UTC)));

        query(restTelling(ApiSession.bearer(TOKEN), new ClientLocale(null, "America/Sao_Paulo")));
        assertEquals(instant, lastContext.clock()
                .instant());
        assertEquals("still the 31st in São Paulo", LocalDate.of(2026, 12, 31), lastContext.today());

        query(restTelling(ApiSession.bearer(TOKEN), new ClientLocale(null, "Asia/Tokyo")));
        assertEquals("already the 1st in Tokyo", LocalDate.of(2027, 1, 1), lastContext.today());
    }

    @Test
    public void theApplicationsClock_isTheContextsInTheProcess_inTheCallsZone() {
        var instant = Instant.parse("2026-12-31T23:30:00Z");
        var told = new ClientLocale(null, "Asia/Tokyo");

        query(new LocalActionRunner(registry.invoker(), ApiSession.bearer(TOKEN), false, () -> null, () -> told,
                () -> Clock.fixed(instant, ZoneOffset.UTC)));
        assertEquals("the application's moment", instant, lastContext.clock()
                .instant());
        assertEquals("in the call's zone", ZoneId.of("Asia/Tokyo"), lastContext.clock()
                .getZone());
        assertEquals(LocalDate.of(2027, 1, 1), lastContext.today());

        query(new LocalActionRunner(registry.invoker(), ApiSession.bearer(TOKEN), false, () -> null, () -> told,
                () -> null));
        assertNotEquals("no clock given: the server's", instant, lastContext.clock()
                .instant());
    }

    private static ActionRunner over(ApiTransport http, ApiSession session) {
        return new HttpActionRunner(new SessionTransport(http, session, "client-1"));
    }

    @Test
    public void aRefusedTokenIsRenewedOnceBothWays() {
        validTokens = Set.of("token-2");
        var renewals = new AtomicInteger();
        var session = new ApiSession() {
            volatile String token = TOKEN;

            @Override
            public String accessToken() {
                return token;
            }

            @Override
            public boolean renew(String refused) {
                renewals.incrementAndGet();
                token = "token-2";
                return true;
            }
        };
        items.put(1L, new Item(1L, "x", List.of()));

        assertEquals("x", rest(session).run(new ItemQuery()
                .withItemId(1L))
                .item()
                .name());
        session.token = TOKEN;
        assertEquals("x", local(session).run(new ItemQuery()
                .withItemId(1L))
                .item()
                .name());
        assertEquals(2, renewals.get());
    }

    // :: The dispatcher itself

    @Test
    public void aWriteSentAgainWithTheSameIdIsCarriedOutOnce() {
        var body = "{\"name\":\"pen\",\"tags\":[]}".getBytes(StandardCharsets.UTF_8);
        var first = dispatcher.dispatch(request("POST", "/items", Map.of(), body, "id-1"));
        var again = dispatcher.dispatch(request("POST", "/items", Map.of(), body, "id-1"));
        assertEquals(200, first.status());
        assertArrayEquals(first.body(), again.body());
        assertEquals(1, creates.get());

        dispatcher.dispatch(request("POST", "/items", Map.of(), body, "id-2"));
        assertEquals("another id is another call", 2, creates.get());
    }

    @Test
    public void aWritesAnswerIsKeptForItsUserAndClient_whateverTheToken() {
        validTokens = Set.of(TOKEN, "token-2");
        var body = "{\"name\":\"pen\",\"tags\":[]}".getBytes(StandardCharsets.UTF_8);
        var first = dispatcher.dispatch(request("POST", "/items", body, "id-1", "Bearer " + TOKEN, "client-1"));
        var renewed = dispatcher.dispatch(request("POST", "/items", body, "id-1", "Bearer token-2", "client-1"));
        assertEquals(200, first.status());
        assertArrayEquals("the same user's call, after a renewal", first.body(), renewed.body());
        assertEquals(1, creates.get());

        var otherBody = "{\"name\":\"pencil\",\"tags\":[]}".getBytes(StandardCharsets.UTF_8);
        var otherTab = dispatcher.dispatch(request("POST", "/items", otherBody, "id-1", "Bearer " + TOKEN,
                "client-2"));
        assertEquals(200, otherTab.status());
        assertEquals("another client of the same user is another call", 2, creates.get());
    }

    @Test
    public void aWriteWithoutAUser_isKeptForItsBodyToo() {
        var anonymous = new ApiRegistry(this::transactions, this::resolve)
                .register(PublicCreate.CONTRACT, context -> action -> (long) creates.incrementAndGet())
                .requireExactly(List.of(PublicCreate.CONTRACT));
        var publicDispatcher = new ApiDispatcher(anonymous);
        publicDispatcher.dispatch(request("POST", "/public", "{\"a\":1}".getBytes(), "id-1", null, "client-1"));
        var another = publicDispatcher.dispatch(request("POST", "/public", "{\"a\":2}".getBytes(), "id-1", null,
                "client-1"));
        assertEquals(200, another.status());
        assertEquals("a client that chose the same ids for another request gets its own answer", 2, creates.get());
    }

    @Test
    public void aWriteThatKeepsNoAnswer_isCarriedOutEachTime() {
        var signIns = new ApiRegistry(this::transactions, this::resolve)
                .register(PublicSignIn.CONTRACT, context -> action -> (long) creates.incrementAndGet())
                .requireExactly(List.of(PublicSignIn.CONTRACT));
        var publicDispatcher = new ApiDispatcher(signIns);
        var body = "{}".getBytes(StandardCharsets.UTF_8);
        var first = publicDispatcher.dispatch(request("POST", "/sign-in", body, "id-1", null, "client-1"));
        var again = publicDispatcher.dispatch(request("POST", "/sign-in", body, "id-1", null, "client-1"));
        assertFalse("a copy never gets the first one's credentials", java.util.Arrays.equals(first.body(),
                again.body()));
        assertEquals(2, creates.get());
        assertFalse(PublicSignIn.CONTRACT.keepsAnswer());
        assertTrue(PublicCreate.CONTRACT.keepsAnswer());
        assertFalse("a read keeps nothing", ItemQuery.CONTRACT.keepsAnswer());
    }

    @Test
    public void aCopyWhileTheFirstStillRuns_isInProgress_andTheFirstIsKept() throws Exception {
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var slow = new ApiRegistry(this::transactions, this::resolve)
                .register(PublicCreate.CONTRACT, context -> action -> {
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return (long) creates.incrementAndGet();
                })
                .requireExactly(List.of(PublicCreate.CONTRACT));
        var slowDispatcher = new ApiDispatcher(slow, new IdempotentWrites(50L));
        var body = "{}".getBytes(StandardCharsets.UTF_8);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var first = pool.submit(() -> slowDispatcher.dispatch(request("POST", "/public", body, "id-1", null,
                    "client-1")));
            started.await();
            var copy = slowDispatcher.dispatch(request("POST", "/public", body, "id-1", null, "client-1"));
            assertEquals(409, copy.status());
            assertTrue(new String(copy.body(), StandardCharsets.UTF_8).contains("\"api.IN_PROGRESS\""));
            release.countDown();
            assertEquals(200, first.get().status());
            var later = slowDispatcher.dispatch(request("POST", "/public", body, "id-1", null, "client-1"));
            assertArrayEquals("sent again later, it gets the first one's answer", first.get().body(), later.body());
        }
        assertEquals(1, creates.get());
    }

    @Test
    public void aWriteThatFailed_isNotKept() {
        var body = "{\"name\":\"pen\",\"tags\":[]}".getBytes(StandardCharsets.UTF_8);
        dispatcher.dispatch(request("POST", "/items", Map.of(), body, "id-1"));
        var duplicate = dispatcher.dispatch(request("POST", "/items", Map.of(), body, "id-2"));
        assertEquals(409, duplicate.status());
        items.clear();
        var again = dispatcher.dispatch(request("POST", "/items", Map.of(), body, "id-2"));
        assertEquals("the copy of a write that failed is carried out", 200, again.status());
        assertEquals(3, creates.get());
    }

    @Test
    public void aPublicWritesAnswerIsKeptForItsClient() {
        var body = "{\"name\":\"pen\",\"tags\":[]}".getBytes(StandardCharsets.UTF_8);
        var anonymous = new ApiRegistry(this::transactions, this::resolve)
                .register(PublicCreate.CONTRACT, context -> action -> {
                    creates.incrementAndGet();
                    return (long) creates.get();
                })
                .requireExactly(List.of(PublicCreate.CONTRACT));
        var publicDispatcher = new ApiDispatcher(anonymous);
        var first = publicDispatcher.dispatch(request("POST", "/public", body, "id-1", null, "client-1"));
        var again = publicDispatcher.dispatch(request("POST", "/public", body, "id-1", null, "client-1"));
        assertArrayEquals("the same client's call sent again", first.body(), again.body());
        assertEquals(1, creates.get());

        var another = publicDispatcher.dispatch(request("POST", "/public", body, "id-1", null, "client-2"));
        assertFalse("another client's answer is its own", java.util.Arrays.equals(first.body(), another.body()));
        assertEquals(2, creates.get());

        publicDispatcher.dispatch(request("POST", "/public", body, "id-1", null, null));
        publicDispatcher.dispatch(request("POST", "/public", body, "id-1", null, null));
        assertEquals("a call that names no client is carried out each time", 4, creates.get());
    }

    /** A public write. */
    private static final class PublicCreate implements ApiAction<PublicCreate.Outcome> {

        record Outcome(Long id) {
        }

        static final ActionContract<PublicCreate, Long, Outcome> CONTRACT = new ActionContract<>(HttpMethod.POST,
                "/public", "item", "Makes something for anyone", ActionAnswer.of(Codecs.LONG, Long.class)) {
            {
                markPublic();
            }

            @Override
            protected void write(ActionRequest request, PublicCreate action) {
                // nothing to send
            }

            @Override
            protected PublicCreate read(ActionRequest request) {
                return new PublicCreate();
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

    /** A public write that gives credentials: it keeps no answer. */
    private static final class PublicSignIn implements ApiAction<PublicCreate.Outcome> {

        static final ActionContract<PublicSignIn, Long, PublicCreate.Outcome> CONTRACT = new ActionContract<>(
                HttpMethod.POST, "/sign-in", "item", "Gives credentials", ActionAnswer.of(Codecs.LONG, Long.class)) {
            {
                markPublic();
                keepNoAnswer();
            }

            @Override
            protected void write(ActionRequest request, PublicSignIn action) {
                // nothing to send
            }

            @Override
            protected PublicSignIn read(ActionRequest request) {
                return new PublicSignIn();
            }

            @Override
            protected PublicCreate.Outcome outcome(ApiReply<Long> reply) {
                return new PublicCreate.Outcome(reply.body());
            }
        };

        @Override
        public ActionContract<?, ?, PublicCreate.Outcome> contract() {
            return CONTRACT;
        }
    }

    @Test
    public void aDatabaseOutOfReach_whileTheTokenIsResolved_isUnavailable() {
        databaseDown = true;
        var answer = dispatcher.dispatch(request("GET", "/items/1", Map.of(), null, null));
        assertEquals(503, answer.status());
        assertTrue(new String(answer.body(), StandardCharsets.UTF_8).contains("api.UNAVAILABLE"));

        var e = assertThrows(ApiException.class, () -> local(ApiSession.bearer(TOKEN)).run(new ItemQuery()
                .withItemId(1L)));
        assertSame(Api.Error.UNAVAILABLE, e.error());
    }

    // :: The registry

    @Test
    public void theRegistryServesExactlyTheDeclaredActions() {
        var missing = assertThrows(IllegalStateException.class, () -> new ApiRegistry(this::transactions, this::resolve)
                .register(ItemQuery.CONTRACT, context -> action -> null)
                .requireExactly(List.of(ItemQuery.CONTRACT, ItemDelete.CONTRACT)));
        assertTrue(missing.getMessage(), missing.getMessage()
                .contains("Without an implementation: [DELETE /items/{itemId} (ItemDelete)]"));

        var extra = assertThrows(IllegalStateException.class, () -> new ApiRegistry(this::transactions, this::resolve)
                .register(ItemQuery.CONTRACT, context -> action -> null)
                .register(ItemDelete.CONTRACT, context -> action -> null)
                .requireExactly(List.of(ItemQuery.CONTRACT)));
        assertTrue(extra.getMessage(), extra.getMessage()
                .contains("Not declared: [DELETE /items/{itemId} (ItemDelete)]"));

        var twice = assertThrows(IllegalStateException.class, () -> new ApiRegistry(this::transactions, this::resolve)
                .register(PublicCreate.CONTRACT, context -> action -> null)
                .register(OtherPublicCreate.CONTRACT, context -> action -> null)
                .requireExactly(List.of(PublicCreate.CONTRACT, OtherPublicCreate.CONTRACT)));
        assertTrue(twice.getMessage(), twice.getMessage()
                .contains("The same method and route twice"));
    }

    @Test
    public void anUnsoundContract_isRefused() {
        var noVariable = new ActionContract<PublicCreate, Long, PublicCreate.Outcome>(HttpMethod.GET, "/items/{itemId}",
                "item", "No path parameter", ActionAnswer.of(Codecs.LONG, Long.class)) {
            @Override
            protected void write(ActionRequest request, PublicCreate action) {
            }

            @Override
            protected PublicCreate read(ActionRequest request) {
                return null;
            }

            @Override
            protected PublicCreate.Outcome outcome(ApiReply<Long> reply) {
                return null;
            }
        };
        assertThrows(IllegalStateException.class, noVariable::validate);

        var getWithBody = new ActionContract<ItemCreate, Long, ItemCreate.Outcome>(HttpMethod.GET, "/items", "item",
                "A GET with a body", ActionAnswer.of(Codecs.LONG, Long.class)) {
            {
                body(Item.CODEC, Item.class, "The item");
            }

            @Override
            protected void write(ActionRequest request, ItemCreate action) {
            }

            @Override
            protected ItemCreate read(ActionRequest request) {
                return null;
            }

            @Override
            protected ItemCreate.Outcome outcome(ApiReply<Long> reply) {
                return null;
            }
        };
        assertThrows(IllegalStateException.class, getWithBody::validate);

        var twice = new ActionContract<ItemCreate, Long, ItemCreate.Outcome>(HttpMethod.POST, "/items", "item",
                "An error twice", ActionAnswer.of(Codecs.LONG, Long.class), ItemError.DUPLICATE, ItemError.DUPLICATE) {
            @Override
            protected void write(ActionRequest request, ItemCreate action) {
            }

            @Override
            protected ItemCreate read(ActionRequest request) {
                return null;
            }

            @Override
            protected ItemCreate.Outcome outcome(ApiReply<Long> reply) {
                return null;
            }
        };
        assertThrows(IllegalStateException.class, twice::validate);
    }

    /** Another action on the route of {@link PublicCreate}. */
    private static final class OtherPublicCreate implements ApiAction<PublicCreate.Outcome> {

        static final ActionContract<OtherPublicCreate, Long, PublicCreate.Outcome> CONTRACT = new ActionContract<>(
                HttpMethod.POST, "/public", "item", "The same route", ActionAnswer.of(Codecs.LONG, Long.class)) {

            @Override
            protected void write(ActionRequest request, OtherPublicCreate action) {
            }

            @Override
            protected OtherPublicCreate read(ActionRequest request) {
                return new OtherPublicCreate();
            }

            @Override
            protected PublicCreate.Outcome outcome(ApiReply<Long> reply) {
                return new PublicCreate.Outcome(reply.body());
            }
        };

        @Override
        public ActionContract<?, ?, PublicCreate.Outcome> contract() {
            return CONTRACT;
        }
    }

    @Test
    public void whatTheRequestGetsWrong() {
        assertEquals(404, dispatcher.dispatch(request("GET", "/nothing", Map.of(), null, null)).status());
        var notAllowed = dispatcher.dispatch(request("PUT", "/items", Map.of(), null, null));
        assertEquals(405, notAllowed.status());
        assertEquals("the methods the path has", "GET, POST", notAllowed.headers().get("Allow"));
        assertTrue(new String(notAllowed.body(), StandardCharsets.UTF_8).contains("api.METHOD_NOT_ALLOWED"));
        var notANumber = dispatcher.dispatch(request("GET", "/items/abc", Map.of(), null, null));
        assertEquals(400, notANumber.status());
        assertTrue(new String(notANumber.body(), StandardCharsets.UTF_8).contains("api.INVALID_INPUT"));
        assertEquals(400, dispatcher.dispatch(request("POST", "/items", Map.of(), "{".getBytes(), null)).status());
        assertEquals(400, dispatcher.dispatch(request("GET", "/items", Map.of("limit", List.of("1", "2")), null,
                null)).status());
        var underItsLeast = dispatcher.dispatch(request("GET", "/items", Map.of("limit", List.of("-1")), null, null));
        assertEquals("a parameter out of its bounds", 400, underItsLeast.status());
        assertTrue(new String(underItsLeast.body(), StandardCharsets.UTF_8).contains("limit is at least 0"));
        assertEquals(200, dispatcher.dispatch(request("GET", "/items", Map.of("limit", List.of("0")), null, null))
                .status());
    }

    private static Comparator<Item> orderOf(List<SortTerm<ItemSearch.ItemSort>> sort) {
        Comparator<Item> order = (a, b) -> 0;
        for (var term : sort) {
            Comparator<Item> byField = term.field() == ItemSearch.ItemSort.NAME ? Comparator.comparing(Item::name)
                    : Comparator.comparing(Item::id);
            order = order.thenComparing(term.descending() ? byField.reversed() : byField);
        }
        return order.thenComparing(Item::id);
    }

    @Test
    public void aListsOrder_goesAsItsTerms_andWhatTheyCannotSayIsRefused() {
        assertEquals(200, dispatcher.dispatch(request("GET", "/items", Map.of("sort", List.of("NAME:desc", "ID")),
                null, null)).status());
        for (var refused : List.of(List.of("PRICE"), List.of("name"), List.of("NAME:up"), List.of("NAME", "ID",
                "NAME:desc"))) {
            var answer = dispatcher.dispatch(request("GET", "/items", Map.of("sort", refused), null, null));
            assertEquals(String.valueOf(refused), 400, answer.status());
            assertTrue(new String(answer.body(), StandardCharsets.UTF_8).contains("api.INVALID_INPUT"));
        }
        var tooMany = dispatcher.dispatch(request("GET", "/items", Map.of("sort", List.of("NAME", "ID", "NAME")),
                null, null));
        assertTrue(new String(tooMany.body(), StandardCharsets.UTF_8).contains("sort takes at most 2 values"));
        var sort = ItemSearch.CONTRACT.params()
                .get(3);
        assertEquals(Integer.valueOf(2), sort.maxItems());
        assertEquals("^(NAME|ID)(:(asc|desc))?$", sort.type()
                .schemaPattern());
    }

    @Test
    public void aBoundIsOnlyForANumber() {
        var name = ItemSearch.CONTRACT.params()
                .get(0);
        assertEquals("name", name.name());
        assertThrows(IllegalArgumentException.class, () -> name.atLeast(1));
        assertNull("refused before it was taken", name.minimum());
    }

    @Test
    public void aPublicAction_hasNoUser_evenWithAToken() {
        var signedIn = dispatcher.dispatch(request("GET", "/items/3/image", Map.of(), null, null));
        assertEquals("the implementation saw no user", 200, signedIn.status());
    }

    @Test
    public void theContractKnowsEachAction() {
        assertEquals(HttpMethod.GET, ItemSearch.CONTRACT.method());
        assertEquals(List.of("name", "tag", "limit", "sort"), ItemSearch.CONTRACT.params()
                .stream()
                .map(p -> p.name())
                .toList());
        assertNotNull(ItemCreate.CONTRACT.body());
        assertTrue(ItemCreate.CONTRACT.isWrite());
        assertEquals(List.of(ItemError.DUPLICATE), ItemCreate.CONTRACT.errors());
        assertTrue(ItemImageQuery.CONTRACT.isPublic());
        assertEquals(List.of("itemId"), ItemQuery.CONTRACT.routeVariables());
        assertEquals("ItemQuery", ItemQuery.CONTRACT.actionName());
    }

    // :: Support

    private ApiRequest request(String method, String path, byte[] body, String requestId, String authorization,
            String clientId) {
        Function<String, String> header = name -> switch (name) {
            case "Authorization" -> authorization;
            case Api.REQUEST_ID_HEADER -> requestId;
            case Api.CLIENT_ID_HEADER -> clientId;
            default -> null;
        };
        return new ApiRequest(method, path, Map.of(), header, body == null ? new byte[0] : body, "127.0.0.1");
    }

    private ApiRequest request(String method, String path, Map<String, List<String>> query, byte[] body,
            String requestId) {
        Function<String, String> header = name -> switch (name) {
            case "Authorization" -> "Bearer " + TOKEN;
            case Api.REQUEST_ID_HEADER -> requestId;
            default -> null;
        };
        return new ApiRequest(method, path, query, header, body == null ? new byte[0] : body, "127.0.0.1");
    }

    /** Hands each request to the dispatcher, as the backend does over HTTP. */
    private final class InMemoryTransport implements ApiTransport {

        @Override
        public Response send(String method, String path, Map<String, String> headers, byte[] body) {
            var cut = path.indexOf('?');
            var query = new LinkedHashMap<String, List<String>>();
            if (cut >= 0) {
                for (var pair : path.substring(cut + 1).split("&")) {
                    var eq = pair.indexOf('=');
                    var name = java.net.URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                    var value = java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                    query.computeIfAbsent(name, n -> new ArrayList<>()).add(value);
                }
            }
            var answer = dispatcher.dispatch(new ApiRequest(method, cut >= 0 ? path.substring(0, cut) : path, query,
                    headers::get, body == null ? new byte[0] : body, "127.0.0.1"));
            return new Response(answer.status(), answer.contentType(), answer.body(), answer.headers());
        }
    }

    private TransactionService transactions() {
        return (TransactionService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { TransactionService.class }, (proxy, method, args) -> {
                    if (!method.getName().equals("requiredCall")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    transactionsOpened.add(method.getName());
                    inTransaction.set(true);
                    try {
                        @SuppressWarnings("unchecked")
                        var work = (Function<Object, Object>) args[0];
                        return work.apply(null);
                    } finally {
                        inTransaction.set(false);
                    }
                });
    }

    private SecurityContext resolve(String token) {
        if (databaseDown) {
            throw new OfflineException(new java.io.IOException("the database does not answer"));
        }
        return validTokens.contains(token) ? user() : null;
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
