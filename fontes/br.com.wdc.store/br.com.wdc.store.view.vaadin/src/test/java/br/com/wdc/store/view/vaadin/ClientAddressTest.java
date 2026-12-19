package br.com.wdc.store.view.vaadin;

import static org.junit.Assert.assertEquals;

import java.lang.ref.Reference;
import java.lang.reflect.Proxy;
import java.util.Map;

import org.junit.After;
import org.junit.Test;

import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.server.VaadinRequest;

/**
 * The client's address is the one the proxy in front saw ({@code X-Real-IP}), or the connection's own; never what the
 * client wrote in {@code X-Forwarded-For}, to which a proxy only appends.
 */
public class ClientAddressTest {

    private static final String CONNECTION = "192.0.2.1";

    @After
    public void tearDown() {
        CurrentInstance.clearAll();
    }

    @Test
    public void withNoProxy_itIsTheConnections() {
        assertEquals(CONNECTION, clientIpWith(Map.of("X-Forwarded-For", "203.0.113.9")));
    }

    @Test
    public void throughAProxy_itIsTheOneTheProxySaw() {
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
            return new StoreVaadinApplication(null).getClientIp();
        } finally {
            // Vaadin holds the current instance by a weak reference: this one must stay reachable until it is read
            Reference.reachabilityFence(request);
        }
    }
}
