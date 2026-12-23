package br.com.wdc.store.view.vaadin;

import static org.junit.Assert.assertEquals;

import java.lang.ref.Reference;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;

import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.server.VaadinRequest;

import br.com.wdc.framework.commons.net.TrustedProxies;

/**
 * The client's address is the one a trusted proxy in front saw ({@code X-Real-IP}), or the connection's own; never
 * what the client wrote in {@code X-Forwarded-For}, to which a proxy only appends, nor an {@code X-Real-IP} from a
 * connection that is no trusted proxy.
 */
public class ClientAddressTest {

    private static final String CONNECTION = "192.0.2.1";

    @After
    public void tearDown() {
        CurrentInstance.clearAll();
        StoreVaadinApplication.useTrustedProxies(TrustedProxies.NONE);
    }

    @Test
    public void withNoProxy_itIsTheConnections() {
        assertEquals(CONNECTION, clientIpWith(Map.of("X-Forwarded-For", "203.0.113.9")));
    }

    @Test
    public void fromAConnectionThatIsNoTrustedProxy_theHeaderIsNotBelieved() {
        StoreVaadinApplication.useTrustedProxies(new TrustedProxies(List.of("10.0.0.5")));

        assertEquals(CONNECTION, clientIpWith(Map.of("X-Real-IP", "198.51.100.7")));
    }

    @Test
    public void throughATrustedProxy_itIsTheOneTheProxySaw() {
        StoreVaadinApplication.useTrustedProxies(new TrustedProxies(List.of(CONNECTION)));

        assertEquals("198.51.100.7", clientIpWith(Map.of(
                "X-Forwarded-For", "203.0.113.9, 198.51.100.7",
                "X-Real-IP", "198.51.100.7")));
    }

    private static String clientIpWith(Map<String, String> headers) {
        var request = (VaadinRequest) Proxy.newProxyInstance(
                VaadinRequest.class.getClassLoader(),
                new Class<?>[] { VaadinRequest.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "getHeader" -> headers.get(args[0]);
                case "getRemoteAddr" -> CONNECTION;
                default -> throw new UnsupportedOperationException(method.getName());
                });
        CurrentInstance.set(VaadinRequest.class, request);
        try {
            return new StoreVaadinApplication(null).getClientAddress();
        } finally {
            // Vaadin holds the current instance by a weak reference: this one must stay reachable until it is read
            Reference.reachabilityFence(request);
        }
    }
}
