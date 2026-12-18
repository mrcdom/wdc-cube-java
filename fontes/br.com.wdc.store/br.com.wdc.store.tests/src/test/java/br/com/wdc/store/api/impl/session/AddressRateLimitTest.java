package br.com.wdc.store.api.impl.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.test.util.MutableClock;

/** The per-address limit of the sign-in actions: a fixed window per clock minute. */
public class AddressRateLimitTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-26T12:00:15Z"));

    @Test
    public void aboveTheLimit_waitsForTheMinuteToTurn() {
        var limit = new AddressRateLimit(() -> 3, clock);
        limit.check("10.0.0.1");
        limit.check("10.0.0.1");
        limit.check("10.0.0.1");
        var e = assertThrows(ApiException.class, () -> limit.check("10.0.0.1"));
        assertTrue(e.is(Api.Error.TOO_MANY_REQUESTS));
        assertEquals("45", e.params().get("seconds"));

        // another address has its own count
        limit.check("10.0.0.2");

        clock.advance(Duration.ofSeconds(45));
        limit.check("10.0.0.1");
        assertEquals("the old windows went at the turn of the minute", 1, limit.size());
    }

    @Test
    public void zeroIsNoLimit() {
        var limit = new AddressRateLimit(() -> 0, clock);
        for (int i = 0; i < 1000; i++) {
            limit.check("10.0.0.1");
        }
    }

    @Test
    public void aCallInTheSameProcess_isNotCounted() {
        var limit = new AddressRateLimit(() -> 1, clock);
        for (int i = 0; i < 10; i++) {
            limit.check(null);
        }
    }
}
