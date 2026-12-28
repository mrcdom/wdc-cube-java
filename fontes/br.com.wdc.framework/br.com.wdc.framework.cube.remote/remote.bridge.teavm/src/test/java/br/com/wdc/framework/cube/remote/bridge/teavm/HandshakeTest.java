package br.com.wdc.framework.cube.remote.bridge.teavm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.util.List;

import org.junit.Test;

public class HandshakeTest {

    @Test
    public void helloCarriesTheLastAnswerTheNewPageTheAddressTheVersionTheKeyAndTheSessionId() {
        var hello = Handshake.hello("route.sig", -1, true, "start?sign=a", "MFkw");

        assertEquals("{\"requestId\":-1,\"clientKey\":\"MFkw\",\"appId\":\"route.sig\",\"protocol\":3,"
                + "\"path\":\"start?sign=a\",\"newPage\":true}", JsonParser.stringify(hello));
        assertFalse(hello.containsKey("event"));
        assertFalse(hello.containsKey("storage"));
    }

    @Test
    public void helloOfAPageAHandshakeOfWhichWasAnsweredIsNotNew() {
        var hello = Handshake.hello("route.sig", 7, false, null, "MFkw");

        assertEquals(7L, hello.get("requestId"));
        assertEquals(false, hello.get("newPage"));
        assertEquals("", hello.get("path"));
    }

    @Test
    public void theRouteOfASessionIdIsItsPartBeforeTheDot() {
        assertEquals("route", Handshake.routeOf("route.sig"));
        assertEquals("route", Handshake.routeOf("route"));
    }

    @Test
    public void theAnsweredRequestIdIsMinusOneWhenTheMessageNamesNone() {
        assertEquals(40L, Handshake.answeredRequestId(JsonParser.parseObject("{\"requestId\":40}")));
        assertEquals(-1L, Handshake.answeredRequestId(JsonParser.parseObject("{\"protocol\":3}")));
    }

    @Test
    public void anAnswerWithTheVersionAKeyAndTheLastRequestIsAccepted() {
        var answer = JsonParser.parseObject("{\"requestId\":-1,\"protocol\":3,\"serverKey\":\"MFkwEw\"}");

        assertEquals(Handshake.Answer.ACCEPTED, Handshake.read(answer));
        assertEquals("MFkwEw", Handshake.serverKey(answer));
    }

    @Test
    public void anAnswerWithNoLastRequestIsUnexpected() {
        var answer = JsonParser.parseObject("{\"protocol\":3,\"serverKey\":\"MFkwEw\"}");

        assertEquals(Handshake.Answer.UNEXPECTED, Handshake.read(answer));
    }

    @Test
    public void unsupportedProtocolIsARefusal() {
        var answer = JsonParser.parseObject("{\"error\":\"unsupported-protocol\",\"protocols\":[2]}");

        assertEquals(Handshake.Answer.REFUSED, Handshake.read(answer));
    }

    @Test
    public void anythingElseIsUnexpected() {
        for (var json : List.of(
                "{\"protocol\":1,\"serverKey\":\"MFkwEw\"}",
                "{\"protocol\":3}",
                "{\"protocol\":3,\"serverKey\":\"\"}",
                "{\"protocol\":3.5,\"serverKey\":\"MFkwEw\"}",
                "{\"scopes\":[]}",
                "{\"error\":\"capacity_exceeded\"}")) {
            var message = JsonParser.parseObject(json);
            assertEquals(json, Handshake.Answer.UNEXPECTED, Handshake.read(message));
        }
        assertNull(Handshake.serverKey(JsonParser.parseObject("{\"serverKey\":7}")));
    }
}
