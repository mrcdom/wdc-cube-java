package br.com.wdc.store.persistence.impl.security;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.time.Duration;

import org.junit.Test;

/** A token is three parts, a header, its claims and their signature, and nothing after them. */
public class JwtUtilTest {

    private static final String SECRET = "a-secret-of-the-tests-long-enough-for-hmac";

    @Test
    public void aTokenOfThreeParts_isRead() {
        var token = JwtUtil.create("s", 1L, "jdoe", Duration.ofMinutes(5), SECRET);
        assertNotNull(JwtUtil.validate(token, SECRET));
    }

    @Test
    public void aTokenWithADotAtTheEnd_orAnEmptyPart_isRefused() {
        var token = JwtUtil.create("s", 1L, "jdoe", Duration.ofMinutes(5), SECRET);
        assertNull("h.p.s. is four parts", JwtUtil.validate(token + ".", SECRET));
        assertNull(JwtUtil.validate(token + "..", SECRET));
        assertNull(JwtUtil.validate("." + token, SECRET));
    }
}
