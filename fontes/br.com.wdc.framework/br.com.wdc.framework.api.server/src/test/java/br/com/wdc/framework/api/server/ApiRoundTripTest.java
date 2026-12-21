package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.util.ArrayList;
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

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTransport;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.RestHttpCall;
import br.com.wdc.framework.api.server.sample.Item;
import br.com.wdc.framework.api.server.sample.ItemCreate;
import br.com.wdc.framework.api.server.sample.ItemDelete;
import br.com.wdc.framework.api.server.sample.ItemError;
import br.com.wdc.framework.api.server.sample.ItemImageQuery;
import br.com.wdc.framework.api.server.sample.ItemQuery;
import br.com.wdc.framework.api.server.sample.ItemSearch;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.domain.transaction.TransactionService;

/**
 * A sample contract called both ways — over REST, through a transport that hands the request to the dispatcher in
 * memory, and in the same process — must answer the same.
 */
public class ApiRoundTripTest {

    private static final String TOKEN = "token-1";

    private final Map<Long, Item> items = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final AtomicInteger creates = new AtomicInteger();
    private final AtomicBoolean inTransaction = new AtomicBoolean();
    private final List<String> transactionsOpened = new ArrayList<>();
    private volatile Set<String> validTokens = Set.of(TOKEN);

    private ApiRegistry registry;
    private ApiDispatcher dispatcher;
    private HttpCall rest;

    @Before
    public void setUp() {
        registry = new ApiRegistry(this::transactions, token -> validTokens.contains(token) ? user() : null)
                .register(ItemQuery.class, (action, context) -> {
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
                .register(ItemSearch.class, (action, context) -> items.values()
                        .stream()
                        .filter(i -> action.name() == null || i.name().contains(action.name()))
                        .filter(i -> i.tags().containsAll(action.tag()))
                        .limit(action.limit() == null ? Long.MAX_VALUE : action.limit())
                        .toList())
                .register(ItemCreate.class, (action, context) -> {
                    assertTrue("a write runs in a transaction", inTransaction.get());
                    creates.incrementAndGet();
                    if (items.values().stream().anyMatch(i -> i.name().equals(action.item().name()))) {
                        throw new ApiException(ItemError.DUPLICATE, Map.of("name", action.item().name()));
                    }
                    var id = ids.incrementAndGet();
                    items.put(id, new Item(id, action.item().name(), action.item().tags()));
                    return id;
                })
                .register(ItemDelete.class, (action, context) -> {
                    if (action.itemId() == 13L) {
                        throw new IllegalStateException("boom");
                    }
                    items.remove(action.itemId());
                    return null;
                })
                .register(ItemImageQuery.class, (action, context) -> {
                    assertNull("a public action called without a session has no user", context.user());
                    return ("image-" + action.itemId()).getBytes(StandardCharsets.UTF_8);
                });
        registry.start();
        dispatcher = new ApiDispatcher(registry);
        rest = new RestHttpCall(new InMemoryTransport());
    }

    @After
    public void tearDown() {
        registry.unbindLocal();
    }

    // :: Both ways

    @Test
    public void overRest() {
        HttpCall.using(rest, () -> {
            exercise();
            return null;
        });
    }

    @Test
    public void inTheSameProcess() {
        registry.bindLocal();
        exercise();
    }

    private void exercise() {
        var session = ApiSession.bearer(TOKEN);

        var id = new ItemCreate()
                .withItem(new Item(null, "red pen", List.of("pen", "red")))
                .run(session)
                .itemId();
        new ItemCreate()
                .withItem(new Item(null, "blue pen", List.of("pen")))
                .run(session);

        var read = new ItemQuery()
                .withItemId(id)
                .run(session);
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
        assertEquals(List.of("red pen"), new ItemSearch()
                .withTag(List.of("pen", "red"))
                .run(session)
                .items()
                .stream()
                .map(Item::name)
                .toList());
        assertEquals(1, new ItemSearch()
                .withName("pen")
                .withLimit(1)
                .run(session)
                .items()
                .size());
        assertArrayEquals("image-7".getBytes(StandardCharsets.UTF_8), new ItemImageQuery()
                .withItemId(7L)
                .run(ApiSession.ANONYMOUS)
                .image());

        try {
            new ItemQuery()
                    .withItemId(999L)
                    .run(session)
                    .item();
            fail();
        } catch (ApiException e) {
            assertSame(ItemError.NOT_FOUND, e.error());
            assertEquals("item.NOT_FOUND", e.code());
        }
        try {
            new ItemQuery()
                    .withItemId(7L)
                    .run(session)
                    .item();
            fail();
        } catch (ApiException e) {
            // the server's mistake: the client is told it as one, never as a failure it did not ask about
            assertSame(Api.Error.INTERNAL, e.error());
        }
        try {
            new ItemCreate()
                    .withItem(new Item(null, "red pen", List.of()))
                    .run(session)
                    .itemId();
            fail();
        } catch (ApiException e) {
            assertSame(ItemError.DUPLICATE, e.error());
            assertEquals(Map.of("name", "red pen"), e.params());
        }
        try {
            new ItemQuery()
                    .withItemId(id)
                    .run(ApiSession.ANONYMOUS)
                    .item();
            fail();
        } catch (ApiException e) {
            assertSame(Api.Error.SESSION_EXPIRED, e.error());
        }
        try {
            new ItemDelete()
                    .withItemId(13L)
                    .run(session);
            fail();
        } catch (ApiException e) {
            assertSame("anything unexpected is INTERNAL", Api.Error.INTERNAL, e.error());
        }

        assertNotNull("an answer without a body still has its timing", new ItemDelete()
                .withItemId(id)
                .run(session)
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
        var e = assertThrows(ApiException.class, () -> HttpCall.using(new RestHttpCall(unknownCode), () -> new ItemQuery()
                .withItemId(1L)
                .run(session)));
        assertSame(Api.Error.INTERNAL, e.error());
        assertTrue(e.getMessage(), e.getMessage()
                .contains("item.NEWER"));

        ApiTransport gateway = (method, path, headers, body) -> new ApiTransport.Response(502, "text/html",
                "<html>Bad Gateway</html>".getBytes(StandardCharsets.UTF_8), Map.of());
        e = assertThrows(ApiException.class, () -> HttpCall.using(new RestHttpCall(gateway), () -> new ItemQuery()
                .withItemId(1L)
                .run(session)));
        assertSame(Api.Error.UNAVAILABLE, e.error());

        ApiTransport bare = (method, path, headers, body) -> new ApiTransport.Response(500, null, new byte[0], Map.of());
        e = assertThrows(ApiException.class, () -> HttpCall.using(new RestHttpCall(bare), () -> new ItemQuery()
                .withItemId(1L)
                .run(session)));
        assertSame(Api.Error.INTERNAL, e.error());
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

        assertEquals("x", HttpCall.using(rest, () -> new ItemQuery()
                .withItemId(1L)
                .run(session)
                .item())
                .name());
        session.token = TOKEN;
        registry.bindLocal();
        assertEquals("x", new ItemQuery()
                .withItemId(1L)
                .run(session)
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
    public void whatTheRequestGetsWrong() {
        assertEquals(404, dispatcher.dispatch(request("GET", "/nothing", Map.of(), null, null)).status());
        assertEquals(405, dispatcher.dispatch(request("PUT", "/items", Map.of(), null, null)).status());
        var notANumber = dispatcher.dispatch(request("GET", "/items/abc", Map.of(), null, null));
        assertEquals(400, notANumber.status());
        assertTrue(new String(notANumber.body(), StandardCharsets.UTF_8).contains("api.INVALID_INPUT"));
        assertEquals(400, dispatcher.dispatch(request("POST", "/items", Map.of(), "{".getBytes(), null)).status());
        assertEquals(400, dispatcher.dispatch(request("GET", "/items", Map.of("limit", List.of("1", "2")), null,
                null)).status());
    }

    @Test
    public void theRecordingKnowsEachAction() {
        var byType = new LinkedHashMap<Class<?>, ActionModel>();
        registry.models().forEach(m -> byType.put(m.type(), m));
        var search = byType.get(ItemSearch.class);
        assertEquals("GET", search.method());
        assertEquals(Set.of("name", "tag", "limit"), search.queryFields().keySet());
        var create = byType.get(ItemCreate.class);
        assertEquals("item", create.bodyField().getName());
        assertTrue(create.isWrite());
        assertEquals(List.of(ItemError.DUPLICATE), create.errors());
        assertTrue(byType.get(ItemImageQuery.class).isPublic());
        assertEquals(Set.of("itemId"), byType.get(ItemQuery.class).pathFields().keySet());
    }

    // :: Support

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

            @Override
            public PrivateKey privateKey() {
                return null;
            }

            @Override
            public String publicKeyBase64() {
                return null;
            }
        };
    }


}
