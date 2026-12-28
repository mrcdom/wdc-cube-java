package br.com.wdc.framework.commons.concurrent;

import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntSupplier;

/**
 * Counts calls per key (a client's address) in a fixed window of a clock minute, and says when a key went past the
 * limit: for how many seconds it must wait, until the minute turns. The count is in this process's memory; the windows
 * of a minute gone are let go of on the first count of a new one.
 */
public final class PerMinuteLimit {

    private static final long MINUTE = 60_000L;

    private static final class Window {
        final long minute;
        final AtomicLong count = new AtomicLong();

        Window(long minute) {
            this.minute = minute;
        }
    }

    private final IntSupplier perMinute;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    /** The minute of the last cleanup. */
    private final AtomicLong cleaned = new AtomicLong(Long.MIN_VALUE);

    /** @param perMinute the limit, read on each count; {@code <= 0}: no limit */
    public PerMinuteLimit(IntSupplier perMinute, Clock clock) {
        this.perMinute = Objects.requireNonNull(perMinute, "perMinute");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Counts a call of {@code key}: {@code 0} when it is within the limit, or else the seconds until the minute turns
     * (at least 1). A {@code null} key, and any key while there is no limit, is not counted.
     */
    public long count(String key) {
        var limit = this.perMinute.getAsInt();
        if (key == null || limit <= 0) {
            return 0;
        }
        long now = this.clock.millis();
        long minute = Math.floorDiv(now, MINUTE);
        long last = this.cleaned.get();
        if (last != minute && this.cleaned.compareAndSet(last, minute)) {
            this.windows.values()
                    .removeIf(w -> w.minute < minute);
        }
        var window = this.windows.compute(key,
                (k, current) -> current == null || current.minute != minute ? new Window(minute) : current);
        if (window.count.incrementAndGet() <= limit) {
            return 0;
        }
        long remaining = MINUTE - Math.floorMod(now, MINUTE);
        return (remaining + 999) / 1000;
    }

    /** How many keys have a window now. */
    public int size() {
        return this.windows.size();
    }
}
