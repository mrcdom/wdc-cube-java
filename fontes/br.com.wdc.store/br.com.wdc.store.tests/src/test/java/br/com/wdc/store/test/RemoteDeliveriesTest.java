package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.security.ChannelCrypto;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.javalin.RemoteHostModule;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.test.util.ActionIntercepts;
import br.com.wdc.store.test.util.RemoteChannelListener;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;
import br.com.wdc.store.view.remote.host.StoreApplicationImpl;
import io.javalin.Javalin;

/**
 * A load the Home starts off the turn of the actions (its products) does not hold the answer of the navigation: the
 * Home goes out at once, saying more is coming ({@code "pending": true}); the products follow, in a message that says
 * nothing more is ({@code "pending": false}).
 */
public class RemoteDeliveriesTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ResetDatabaseRule resetDb = new ResetDatabaseRule(env);

    private static final String BROWSER = "7b32e816a191:0";
    private static final String LOGIN = "c677cda52d14";
    private static final String HOME_PRODUCTS = "a1b2c3d4e5f6";

    private static final ActionIntercepts INTERCEPTS = new ActionIntercepts();
    private static final Defer CLEAN_UP = new Defer();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static Javalin javalin;

    @BeforeClass
    public static void startHost() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = new RemoteApplicationRegistry<>(security, StoreApplicationImpl::createApp);
        StoreApplicationImpl.initialize(registry, (session, clientAddress, locale) -> INTERCEPTS.overTheEnvironment()
                .apply(session));
        var module = new RemoteHostModule<>(registry, new String[0]);
        module.start(CLEAN_UP);
        javalin = Javalin.create(module::configure)
                .start("127.0.0.1", 0);
    }

    @AfterClass
    public static void stopHost() {
        if (javalin != null) {
            javalin.stop();
        }
        CLEAN_UP.run();
    }

    @Test
    public void theHomeGoesOutAtOnce_andItsProductsFollow() throws Exception {
        var loadStarted = new CountDownLatch(1);
        var letLoad = new CountDownLatch(1);
        INTERCEPTS.around(ProductListQuery.class, (action, next) -> {
            loadStarted.countDown();
            try {
                letLoad.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return next.run(action);
        });
        try {
            var base = "http://127.0.0.1:" + javalin.port();
            var init = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/session/init"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            var appId = JsonParser.parseString(init.body())
                    .getAsJsonObject()
                    .get("appId")
                    .getAsString();
            var listener = new RemoteChannelListener();
            var ws = HTTP.newWebSocketBuilder()
                    .buildAsync(URI.create(base.replaceFirst("^http", "ws") + "/dispatcher/" + appId), listener)
                    .join();
            try {
                var pair = ChannelCrypto.newKeyPair();
                ws.sendText("{\"requestId\":-1,\"protocol\":2,\"clientKey\":\"" + ChannelCrypto.encodePublicKey(pair.getPublic())
                        + "\"}", true)
                        .join();
                var serverKey = JsonParser.parseString(listener.next())
                        .getAsJsonObject()
                        .get("serverKey")
                        .getAsString();
                var key = ChannelCrypto.deriveKey(pair.getPrivate(), ChannelCrypto.decodePublicKey(serverKey), appId);
                ws.sendText("{\"requestId\":1,\"event\":[\"" + BROWSER + ":-1\"],\"" + BROWSER
                        + "\":{\"p.path\":\"\"}}", true)
                        .join();
                listener.awaitView(LOGIN);
                var login = listener.viewOf(LOGIN);
                listener.drain();
                ws.sendText("{\"requestId\":2,\"event\":[\"" + login + ":1\"],\"" + login
                        + "\":{\"p.userName\":\"jdoe\",\"p.password\":\"" + ChannelCrypto.cipher(key, "jdoe")
                        + "\"}}", true)
                        .join();

                var answer = nextMatching(listener, m -> m.has("requestId") && m.get("requestId")
                        .getAsLong() == 2);
                assertNotNull("the sign-in is answered", answer);
                assertTrue("the load started", loadStarted.await(5, TimeUnit.SECONDS));
                assertTrue("the Home goes out while its products load: " + answer, answer.has("pending")
                        && answer.get("pending")
                                .getAsBoolean());
                // the Home is drawn while its products are still held (in this answer or a write of the same request)
                listener.awaitView(HOME_PRODUCTS);

                letLoad.countDown();
                var settled = nextMatching(listener, m -> m.has("pending") && !m.get("pending")
                        .getAsBoolean());
                assertNotNull("a message says nothing more is coming", settled);
                assertEquals("it answers no request: it names the last one run", 2, settled.get("requestId")
                        .getAsLong());
            } finally {
                ws.abort();
            }
        } finally {
            letLoad.countDown();
            INTERCEPTS.clear(ProductListQuery.class);
        }
    }

    private static JsonObject nextMatching(RemoteChannelListener listener,
            java.util.function.Predicate<JsonObject> wanted) throws InterruptedException {
        var until = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < until) {
            var text = listener.messages.poll(100, TimeUnit.MILLISECONDS);
            if (text != null) {
                var message = JsonParser.parseString(text)
                        .getAsJsonObject();
                if (wanted.test(message)) {
                    return message;
                }
            }
        }
        return null;
    }
}
