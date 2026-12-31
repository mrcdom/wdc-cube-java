package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SignIn;
import br.com.wdc.framework.api.session.SignInChallenge;
import br.com.wdc.framework.api.session.SignInChallenge.UserName;
import br.com.wdc.store.domain.purchase.PurchaseCriteria;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A write runs once per request id ({@code X-Request-Id}), requester, method and address, however many times the
 * request arrives — as when a browser sends a call again on its own after the connection it reused dropped. The
 * requester is the user and the client ({@code X-Client-Id}), whatever session or token carries the call; without a
 * user, the client alone, and the body is part of the call. A write that gives credentials (a sign-in, a resume, a
 * renewal) keeps no answer: a copy is carried out again.
 */
public class IdempotentWritesRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** A checkout of one coffee maker, of {@code quantity} units, under its id. */
    private static String checkout(String checkoutId, int quantity) {
        return "{\"checkoutId\":\"" + checkoutId + "\",\"lines\":[{\"productId\":" + DBReset.COFFEE_MAKER_ID
                + ",\"quantity\":" + quantity + "}]}";
    }

    /** A checkout of one coffee maker, under an id of its own: another purchase. */
    private static String oneCoffeeMaker() {
        return checkout(newId(), 1);
    }

    private record Answer(int status, String body) {
    }

    private static Answer post(String path, String body, RestSession session, String requestId) throws Exception {
        return send(path, body, session, null, requestId);
    }

    /** A POST with what it is given: no session, client or id when {@code null}. */
    private static Answer send(String path, String body, RestSession session, String clientId, String requestId)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(env.baseUrl() + "/api" + path))
                .header("Content-Type", "application/json");
        if (session != null) {
            request.header("Authorization", "Bearer " + session.session()
                    .accessToken());
        }
        if (clientId != null) {
            request.header("X-Client-Id", clientId);
        }
        if (requestId != null) {
            request.header("X-Request-Id", requestId);
        }
        var response = HTTP.send(request.POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        return new Answer(response.statusCode(), response.body());
    }

    private static Answer buy(RestSession session, String requestId) throws Exception {
        return post("/purchases", oneCoffeeMaker(), session, requestId);
    }

    private static int purchasesOf(RestSession session) {
        return PurchaseRepository.BEAN.get()
                .count(new PurchaseCriteria()
                        .withUserId(session.userId()));
    }

    private static String newId() {
        return UUID.randomUUID()
                .toString();
    }

    @Test
    public void aRequestIdTooLong_isRefused_beforeWhoIsAsking() throws Exception {
        var tooLong = "x".repeat(65);
        var withoutToken = post("/purchases", oneCoffeeMaker(), null, tooLong);
        assertEquals("read before the token", 400, withoutToken.status());
        assertTrue(withoutToken.body(), withoutToken.body()
                .contains("api.INVALID_INPUT"));
        assertTrue(withoutToken.body(), withoutToken.body()
                .contains("X-Request-Id is longer than 64"));
    }

    @Test
    public void aLineWithoutItsProductOrItsQuantity_isARequestMalformed() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var noProduct = post("/purchases", "{\"checkoutId\":\"" + newId() + "\",\"lines\":[{\"quantity\":1}]}", jdoe,
                newId());
        assertEquals(400, noProduct.status());
        assertTrue(noProduct.body(), noProduct.body()
                .contains("api.INVALID_INPUT"));
        var noQuantity = post("/purchases", "{\"checkoutId\":\"" + newId() + "\",\"lines\":[{\"productId\":"
                + DBReset.COFFEE_MAKER_ID + "}]}", jdoe, newId());
        assertEquals(400, noQuantity.status());
        assertTrue(noQuantity.body(), noQuantity.body()
                .contains("api.INVALID_INPUT"));
        var zero = post("/purchases", checkout(newId(), 0), jdoe, newId());
        assertTrue("a quantity below 1 is still the purchase's own refusal: " + zero.body(), zero.body()
                .contains("purchase.INVALID_ITEM"));
    }

    @Test
    public void theSameRequestTwice_writesOnce_andAnswersTheSame() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var request = newId();
        var first = buy(jdoe, request);
        var again = buy(jdoe, request);
        assertEquals(200, first.status());
        assertEquals(first, again);
        assertEquals(before + 1, purchasesOf(jdoe));
    }

    @Test
    public void anotherRequestId_isAnotherWrite() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        buy(jdoe, newId());
        buy(jdoe, newId());
        assertEquals(before + 2, purchasesOf(jdoe));
    }

    @Test
    public void aRequestWithoutAnId_isCarriedOutEachTime() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        buy(jdoe, null);
        buy(jdoe, null);
        assertEquals(before + 2, purchasesOf(jdoe));
    }

    @Test
    public void theSameIdFromAnotherSessionOfTheUser_isTheSameWrite() throws Exception {
        var mine = RestSession.signIn("jdoe");
        var renewedElsewhere = RestSession.signIn("jdoe");
        var before = purchasesOf(mine);
        var request = newId();
        var first = buy(mine, request);
        var again = buy(renewedElsewhere, request);
        assertEquals("the write is the user's, whatever token carries it", first, again);
        assertEquals(before + 1, purchasesOf(mine));
    }

    @Test
    public void theSameIdFromAnotherUser_isAnotherWrite() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var jroe = RestSession.signIn("jroe");
        var request = newId();
        var mine = buy(jdoe, request);
        var hers = buy(jroe, request);
        assertNotEquals(mine.body(), hers.body());
    }

    @Test
    public void theSameIdFromAnotherClientOfTheUser_isAnotherWrite() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var request = newId();
        var mine = send("/purchases", oneCoffeeMaker(), jdoe, "tab-1", request);
        var otherTab = send("/purchases", oneCoffeeMaker(), jdoe, "tab-2", request);
        assertEquals(200, mine.status());
        assertEquals(200, otherTab.status());
        assertNotEquals("the answer is kept for the user and the client", mine.body(), otherTab.body());
        assertEquals(before + 2, purchasesOf(jdoe));

        var again = send("/purchases", oneCoffeeMaker(), jdoe, "tab-1", request);
        assertEquals("the same client's copy", mine, again);
        assertEquals(before + 2, purchasesOf(jdoe));
    }

    // :: A public write is kept for the client that sent it (X-Client-Id), and for its body

    private static Answer challenge(String clientId, String requestId) throws Exception {
        return challenge(clientId, requestId, "jdoe");
    }

    private static Answer challenge(String clientId, String requestId, String userName) throws Exception {
        return send("/auth/challenge", "{\"userName\":\"" + userName + "\"}", null, clientId, requestId);
    }

    @Test
    public void aPublicWriteWithAnotherBody_isAnotherWrite() throws Exception {
        var client = newId();
        var request = newId();
        var mine = challenge(client, request, "jdoe");
        var another = challenge(client, request, "jroe");
        assertEquals(200, another.status());
        assertNotEquals("without a user, the client is only what it says: the body tells the call too", mine.body(),
                another.body());
    }

    // :: A write that gives credentials keeps no answer

    @Test
    public void aSignInSentAgain_isCarriedOutAgain_andItsSpentNonceRefusesIt() throws Exception {
        var challenge = TestEnvironment.actions(ApiSession.ANONYMOUS)
                .run(new SignInChallenge()
                        .withUser(new UserName("jdoe")))
                .challenge();
        var proof = new Scram(new JceCryptoProvider())
                .respond("jdoe", "jdoe", challenge.nonce(), challenge.salt(), challenge.iterations())
                .proof();
        var body = "{\"userName\":\"jdoe\",\"proof\":\"" + proof + "\",\"nonce\":\"" + challenge.nonce() + "\"}";
        var client = newId();
        var request = newId();
        var first = send("/auth/login", body, null, client, request);
        var copy = send("/auth/login", body, null, client, request);
        assertEquals(200, first.status());
        assertEquals("a copy never gets the first one's tokens", 401, copy.status());
    }

    @Test
    public void aResumeSentAgain_isAnotherSession() throws Exception {
        var persistentToken = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();
        var body = "{\"token\":\"" + persistentToken + "\"}";
        var client = newId();
        var request = newId();
        var first = send("/auth/resume", body, null, client, request);
        var copy = send("/auth/resume", body, null, client, request);
        assertEquals(200, first.status());
        assertEquals(200, copy.status());
        assertNotEquals("carried out again: its own session", first.body(), copy.body());
    }

    @Test
    public void theWritesThatGiveCredentials_keepNoAnswer() {
        assertFalse(SignIn.CONTRACT.keepsAnswer());
        assertFalse(SessionResume.CONTRACT.keepsAnswer());
        assertFalse(SessionRenew.CONTRACT.keepsAnswer());
        assertTrue("a challenge gives none", SignInChallenge.CONTRACT.keepsAnswer());
    }

    @Test
    public void aPublicWriteSentAgainByItsClient_answersTheSame() throws Exception {
        var client = newId();
        var request = newId();
        var first = challenge(client, request);
        var again = challenge(client, request);
        assertEquals(200, first.status());
        assertEquals("the challenge it made, not another one", first, again);
    }

    @Test
    public void aPublicWritesAnswer_isNotGivenToAnotherClient() throws Exception {
        var request = newId();
        var mine = challenge(newId(), request);
        var theirs = challenge(newId(), request);
        assertEquals(200, theirs.status());
        assertNotEquals("another client's challenge is its own", mine.body(), theirs.body());
    }

    @Test
    public void aPublicWriteWithoutAClient_isCarriedOutEachTime() throws Exception {
        var request = newId();
        var first = challenge(null, request);
        var again = challenge(null, request);
        assertNotEquals(first.body(), again.body());
    }

    @Test
    public void theSameIdOnAnotherAddress_isAnotherWrite() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var request = newId();
        var first = post("/purchases", oneCoffeeMaker(), jdoe, request);
        var withQuery = post("/purchases?again=1", oneCoffeeMaker(), jdoe, request);
        assertEquals(200, first.status());
        assertEquals(200, withQuery.status());
        assertNotEquals(first.body(), withQuery.body());
        assertEquals(before + 2, purchasesOf(jdoe));
    }

    /** A separator written encoded inside a value is not a separator: {@code ?a=1%26b=2} is not {@code ?a=1&b=2}. */
    @Test
    public void anEncodedSeparator_isNotTheSeparator() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var request = newId();
        var encoded = post("/purchases?a=1%26b=2", oneCoffeeMaker(), jdoe, request);
        var split = post("/purchases?a=1&b=2", oneCoffeeMaker(), jdoe, request);
        assertEquals(200, encoded.status());
        assertEquals(200, split.status());
        assertNotEquals(encoded.body(), split.body());
        assertEquals(before + 2, purchasesOf(jdoe));
    }

    @Test
    public void aRequestThatFailed_isCarriedOutAgain() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var request = newId();
        var broken = post("/purchases", checkout(newId(), 0), jdoe, request);
        assertEquals(400, broken.status());
        var fixed = buy(jdoe, request);
        assertEquals(200, fixed.status());
        assertEquals(before + 1, purchasesOf(jdoe));
    }

    @Test
    public void aCheckoutSentAgainUnderAnotherRequestId_answersThePurchaseItMade() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var body = oneCoffeeMaker();
        var first = post("/purchases", body, jdoe, newId());
        // the answer of the first was lost, and the user clicks again: another call, the same checkout
        var again = post("/purchases", body, jdoe, newId());
        assertEquals(200, first.status());
        assertEquals(first.body(), again.body());
        assertEquals(before + 1, purchasesOf(jdoe));
    }

    @Test
    public void copiesArrivingTogether_writeOnce() throws Exception {
        var jdoe = RestSession.signIn("jdoe");
        var before = purchasesOf(jdoe);
        var request = newId();
        try (var pool = Executors.newFixedThreadPool(8)) {
            var copies = new ArrayList<Callable<Answer>>();
            for (int i = 0; i < 8; i++) {
                copies.add(() -> buy(jdoe, request));
            }
            var answers = new ArrayList<Answer>();
            for (var f : pool.invokeAll(copies)) {
                answers.add(f.get());
            }
            answers.forEach(a -> assertEquals(answers.getFirst(), a));
        }
        assertEquals(before + 1, purchasesOf(jdoe));
    }

}
