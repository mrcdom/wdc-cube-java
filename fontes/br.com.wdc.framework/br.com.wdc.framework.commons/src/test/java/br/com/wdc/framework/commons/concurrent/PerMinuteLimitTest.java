package br.com.wdc.framework.commons.concurrent;

import static org.junit.Assert.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

/** A count per key in a fixed window of a clock minute. */
public class PerMinuteLimitTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-28T12:00:15Z"));

    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    @Test
    public void aKeyPastTheLimit_waitsUntilTheMinuteTurns() {
        var limit = new PerMinuteLimit(() -> 2, clock);
        assertEquals(0, limit.count("10.0.0.1"));
        assertEquals(0, limit.count("10.0.0.1"));
        assertEquals("45 s left in the minute", 45, limit.count("10.0.0.1"));
        assertEquals("another key has its own count", 0, limit.count("10.0.0.2"));

        now.set(Instant.parse("2026-12-28T12:01:00Z"));
        assertEquals("a new minute counts again", 0, limit.count("10.0.0.1"));
        assertEquals("the windows of the minute gone were let go of", 1, limit.size());
    }

    @Test
    public void noLimit_andNoKey_countNothing() {
        var off = new PerMinuteLimit(() -> 0, clock);
        for (int i = 0; i < 10; i++) {
            assertEquals(0, off.count("10.0.0.1"));
        }
        var limit = new PerMinuteLimit(() -> 1, clock);
        assertEquals(0, limit.count(null));
        assertEquals(0, limit.count(null));
        assertEquals(0, limit.size());
    }
}
