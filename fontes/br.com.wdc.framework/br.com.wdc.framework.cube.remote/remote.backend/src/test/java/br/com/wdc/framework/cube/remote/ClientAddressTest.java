package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * The address of a remote session's client: the attached socket's, and the last one's after it closed, so an action
 * that ends after its page went away still knows whom it ran for.
 */
public class ClientAddressTest {

    private static WebSocketConnection socket(String id, String clientIp) {
        return new WebSocketConnection() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void sendText(String text) {
                // NOOP
            }

            @Override
            public void close(int code, String reason) {
                // NOOP
            }

            @Override
            public String clientIp() {
                return clientIp;
            }
        };
    }

    @Test
    public void withNoSocketEver_thereIsNone() {
        var support = HostActionsOneAtATimeTest.supportOf(new FakeApp());

        assertNull(support.getClientAddress());
        assertEquals("for the log", "127.0.0.1", support.getClientIp());
    }

    @Test
    public void afterItsSocketCloses_theLastAddressStays() {
        var support = HostActionsOneAtATimeTest.supportOf(new FakeApp());
        var first = socket("a", "198.51.100.7");

        support.setWsSession(first);
        assertEquals("198.51.100.7", support.getClientAddress());

        support.detach(first);
        assertEquals("198.51.100.7", support.getClientAddress());

        support.setWsSession(socket("b", "203.0.113.9"));
        assertEquals("the socket attached now", "203.0.113.9", support.getClientAddress());
    }

    @Test
    public void aSocketThatKnowsNoAddress_leavesTheLastOne() {
        var support = HostActionsOneAtATimeTest.supportOf(new FakeApp());

        support.setWsSession(socket("a", "198.51.100.7"));
        support.setWsSession(socket("b", null));

        assertEquals("198.51.100.7", support.getClientAddress());
    }
}
