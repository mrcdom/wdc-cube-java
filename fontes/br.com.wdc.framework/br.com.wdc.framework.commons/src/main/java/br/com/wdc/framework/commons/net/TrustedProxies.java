package br.com.wdc.framework.commons.net;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The proxies in front of the server whose {@code X-Real-IP} is believed: each one an address ({@code 10.0.0.5},
 * {@code ::1}) or a range in CIDR ({@code 172.30.0.0/24}, {@code fd00::/8}). A proxy overwrites {@code X-Real-IP} with
 * the address that connected to it, so the header names the client only on a connection that comes from the proxy.
 * From anyone else it is whatever the client sent, and the connection's own address is the client's. Without proxies,
 * the header is never believed.
 * <p>
 * Only literal addresses: a host name is refused, since resolving it would ask the DNS and its answer may change. An
 * IPv4 address is four decimal octets; an IPv6 one has a {@code :} and no zone ({@code fe80::1%eth0} is refused).
 * Nothing here ever asks the DNS.
 */
public final class TrustedProxies {

    /** No proxy: the connection's address is always the client's. */
    public static final TrustedProxies NONE = new TrustedProxies(List.of());

    /** The header a proxy in front overwrites with the address that connected to it. */
    public static final String HEADER = "X-Real-IP";

    private record Range(byte[] network, int bits) {

        boolean contains(byte[] address) {
            if (address.length != this.network.length) {
                return false;
            }
            var whole = this.bits / 8;
            for (var i = 0; i < whole; i++) {
                if (address[i] != this.network[i]) {
                    return false;
                }
            }
            var rest = this.bits % 8;
            if (rest == 0) {
                return true;
            }
            var mask = (0xFF << (8 - rest)) & 0xFF;
            return (address[whole] & mask) == (this.network[whole] & mask);
        }
    }

    private final List<Range> ranges;

    /** @throws IllegalArgumentException for an entry that is not an address or a range */
    public TrustedProxies(Collection<String> entries) {
        var list = new ArrayList<Range>();
        for (var entry : entries) {
            var text = entry == null ? "" : entry.trim();
            if (!text.isEmpty()) {
                list.add(rangeOf(text));
            }
        }
        this.ranges = List.copyOf(list);
    }

    /** Whether no proxy is trusted: then the header is never believed. */
    public boolean isEmpty() {
        return this.ranges.isEmpty();
    }

    /** Whether {@code address}, a literal address, is one of the proxies. */
    public boolean contains(String address) {
        if (address == null || this.ranges.isEmpty()) {
            return false;
        }
        var bytes = literalOrNull(address);
        if (bytes == null) {
            return false;
        }
        for (var range : this.ranges) {
            if (range.contains(bytes)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The client's address: {@code realIp} (the {@code X-Real-IP} header) when {@code peer}, the address that
     * connected, is a proxy and the header holds a literal address; {@code peer} otherwise. Either comes without the
     * brackets of an IPv6 address ({@code [::1]} is {@code ::1}), so the same client has the same address whatever
     * transport it came by.
     */
    public String clientAddress(String peer, String realIp) {
        var bare = peer == null ? null : unbracketed(peer.trim());
        var told = realIp == null ? null : unbracketed(realIp.trim());
        if (told != null && literalOrNull(told) != null && this.contains(bare)) {
            return told;
        }
        return bare;
    }

    private static Range rangeOf(String entry) {
        var slash = entry.indexOf('/');
        var host = slash < 0 ? entry : entry.substring(0, slash);
        var network = literalOrNull(host);
        if (network == null) {
            throw new IllegalArgumentException("Not an address or a CIDR range: '" + entry + "'");
        }
        var max = network.length * 8;
        var bits = max;
        if (slash >= 0) {
            var text = entry.substring(slash + 1);
            if (text.isEmpty() || text.length() > 3 || !text.chars()
                    .allMatch(c -> c >= '0' && c <= '9')) {
                throw new IllegalArgumentException("Not an address or a CIDR range: '" + entry + "'");
            }
            bits = Integer.parseInt(text);
            if (bits > max) {
                throw new IllegalArgumentException("Not an address or a CIDR range: '" + entry + "'");
            }
        }
        return new Range(network, bits);
    }

    private static String unbracketed(String text) {
        return text.length() > 2 && text.startsWith("[") && text.endsWith("]") ? text.substring(1, text.length() - 1)
                : text;
    }

    /**
     * The bytes of a literal IPv4 or IPv6 address, or {@code null} for anything else (a host name included). An IPv4
     * address is parsed here, octet by octet. Only ASCII text with a {@code :} that starts with a hexadecimal digit or a
     * {@code :} goes to {@link InetAddress}: it reads that as an IPv6 literal, and refuses it without asking the DNS
     * when it is none. Any other start ({@code .:1}) it would look up as a host name.
     */
    private static byte[] literalOrNull(String text) {
        var bare = unbracketed(text);
        if (bare.isEmpty()) {
            return null;
        }
        if (bare.indexOf(':') < 0) {
            return ipv4OrNull(bare);
        }
        if (!isHexDigit(bare.charAt(0)) && bare.charAt(0) != ':') {
            return null;
        }
        for (var i = 0; i < bare.length(); i++) {
            var c = bare.charAt(i);
            if (!isHexDigit(c) && c != ':' && c != '.') {
                return null;
            }
        }
        try {
            return InetAddress.getByName(bare)
                    .getAddress();
        } catch (Exception notAnAddress) {
            return null;
        }
    }

    /** An ASCII hexadecimal digit: {@link Character#isDigit} takes the digits of every script. */
    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static byte[] ipv4OrNull(String text) {
        var parts = text.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        var bytes = new byte[4];
        for (var i = 0; i < 4; i++) {
            var part = parts[i];
            if (part.isEmpty() || part.length() > 3) {
                return null;
            }
            for (var j = 0; j < part.length(); j++) {
                if (part.charAt(j) < '0' || part.charAt(j) > '9') {
                    return null;
                }
            }
            var value = Integer.parseInt(part);
            if (value > 255) {
                return null;
            }
            bytes[i] = (byte) value;
        }
        return bytes;
    }
}
