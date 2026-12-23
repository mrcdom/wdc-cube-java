package br.com.wdc.framework.commons.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;

import org.junit.Test;

public class TrustedProxiesTest {

    @Test
    public void withoutProxies_theHeaderIsNeverBelieved() {
        assertEquals("203.0.113.9", TrustedProxies.NONE.clientAddress("203.0.113.9", "198.51.100.1"));
        assertTrue(TrustedProxies.NONE.isEmpty());
    }

    @Test
    public void fromAListedProxy_theHeaderNamesTheClient() {
        var proxies = new TrustedProxies(List.of("172.30.0.10"));

        assertEquals("198.51.100.1", proxies.clientAddress("172.30.0.10", "198.51.100.1"));
        assertEquals("from anyone else, the header is whatever the client sent", "172.30.0.11",
                proxies.clientAddress("172.30.0.11", "198.51.100.1"));
    }

    @Test
    public void aRange_holdsItsAddressesOnly() {
        var proxies = new TrustedProxies(List.of("172.30.0.0/24", "10.0.0.0/7", "fd00::/8"));

        assertTrue(proxies.contains("172.30.0.255"));
        assertFalse(proxies.contains("172.30.1.0"));
        assertTrue(proxies.contains("11.255.255.255"));
        assertFalse(proxies.contains("12.0.0.0"));
        assertTrue(proxies.contains("fd12::1"));
        assertFalse(proxies.contains("fe80::1"));
        assertFalse("an IPv4 address is never in an IPv6 range", proxies.contains("253.0.0.1"));
    }

    @Test
    public void anIpv6Address_comesWithoutItsBrackets() {
        var proxies = new TrustedProxies(List.of("::1"));

        assertEquals("2001:db8::7", proxies.clientAddress("[::1]", "[2001:db8::7]"));
        assertEquals("::1", TrustedProxies.NONE.clientAddress("[::1]", null));
    }

    @Test
    public void aHeaderThatIsNoAddress_isNotBelieved() {
        var proxies = new TrustedProxies(List.of("10.0.0.5"));

        assertEquals("10.0.0.5", proxies.clientAddress("10.0.0.5", "localhost"));
        assertEquals("10.0.0.5", proxies.clientAddress("10.0.0.5", "1.2.3.4, 5.6.7.8"));
        assertEquals("10.0.0.5", proxies.clientAddress("10.0.0.5", ""));
        assertEquals("10.0.0.5", proxies.clientAddress("10.0.0.5", null));
    }

    @Test
    public void whatIsNoLiteralAddress_isRefused() {
        for (var entry : List.of("localhost", "proxy.example.com", "10.0.0", "10.0.0.256", "10.0.0.0/33", "::/129",
                "fe80::1%eth0", "10.0.0.0/", "0x7f.0.0.1")) {
            try {
                new TrustedProxies(List.of(entry));
                fail("accepted " + entry);
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
    }

    /**
     * What {@link java.net.InetAddress} would look up as a host name, instead of reading it as a literal, is no
     * address: an IPv6 that does not start with a hexadecimal digit or a {@code :}, a digit of another script.
     */
    @Test
    public void whatTheResolverWouldLookUp_isNoAddress() {
        var proxies = new TrustedProxies(List.of("10.0.0.5"));

        for (var told : List.of(".:1", "-:1", "g::1", "\u0663::1", "::\u0661", "\u0661.2.3.4",
                "cafe.babe.dead.beef")) {
            assertEquals(told, "10.0.0.5", proxies.clientAddress("10.0.0.5", told));
            try {
                new TrustedProxies(List.of(told));
                fail("accepted " + told);
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
    }

    @Test
    public void blankEntries_areNoProxy() {
        assertTrue(new TrustedProxies(List.of("", "  ")).isEmpty());
    }
}
