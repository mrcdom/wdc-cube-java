package br.com.wdc.store.view.remote.shell.cn1.bridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** What answers the hello: the host's key, this client's version and the last request the host ran. */
class BridgeSessionHandshakeTest {

    private static Map<String, Object> answer(Object requestId, Object protocol, Object serverKey) {
        Map<String, Object> answer = new HashMap<>();
        if (requestId != null) {
            answer.put("requestId", requestId);
        }
        if (protocol != null) {
            answer.put("protocol", protocol);
        }
        if (serverKey != null) {
            answer.put("serverKey", serverKey);
        }
        return answer;
    }

    @Test
    void theKeyTheVersionAndTheLastRequest_answerTheHello() {
        assertTrue(BridgeSession.answersHandshake(answer(-1, 2, "MFkwEw")));
        assertTrue(BridgeSession.answersHandshake(answer(7.0, 2.0, "MFkwEw")));
    }

    @Test
    void aMessageWithoutOneOfThem_answersNoHello() {
        assertFalse(BridgeSession.answersHandshake(answer(-1, 2, null)));
        assertFalse(BridgeSession.answersHandshake(answer(-1, 2, "")));
        assertFalse(BridgeSession.answersHandshake(answer(-1, 1, "MFkwEw")));
        assertFalse(BridgeSession.answersHandshake(answer(null, 2, "MFkwEw")));
        assertFalse(BridgeSession.answersHandshake(answer(-1, null, "MFkwEw")));
    }
}
