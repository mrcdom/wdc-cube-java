package br.com.wdc.store.api.impl.session;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntSupplier;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.domain.StoreConfig;

/**
 * Limits the sign-in actions (challenge, sign-in, resume, renew) per client address and minute: they are public — no
 * token yet —, and a password guessed by brute force goes through here. Fixed window per clock minute; above the
 * limit, {@link Api.Error#TOO_MANY_REQUESTS} with the seconds until the minute turns ({@code seconds}).
 * <p>
 * Over REST and from a remote view alike: a call in the same process counts the address its application gives (a
 * remote view's socket's, the last one's after it closed), and one with no address (an application with no client
 * elsewhere) is held by the per-account limit alone ({@code LoginThrottle}). The count is per instance, in memory:
 * with N instances, an address gets up to N times the limit. The address is the client's: behind a proxy listed in
 * {@code [server] trustedProxies}, the one it tells; otherwise the connection's.
 */
final class AddressRateLimit {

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
    /** The minute of the last cleanup; older windows go on the first count of a new minute. */
    private final AtomicLong cleaned = new AtomicLong(Long.MIN_VALUE);

    /** The sign-ins' own, at {@code [security] auth.requestsPerMinute}: one per registry, as each server has its own. */
    static AddressRateLimit forSignIns() {
        return new AddressRateLimit(StoreConfig::getAuthRequestsPerMinute, Clock.systemUTC());
    }

    /** @param perMinute the limit, read on each count; {@code <= 0}: no limit */
    AddressRateLimit(IntSupplier perMinute, Clock clock) {
        this.perMinute = perMinute;
        this.clock = clock;
    }

    /** Counts a call from {@code address}; none in the same process ({@code null}). */
    void check(String address) {
        var limit = perMinute.getAsInt();
        if (address == null || limit <= 0) {
            return;
        }
        long now = clock.millis();
        long minute = Math.floorDiv(now, MINUTE);
        long last = cleaned.get();
        if (last != minute && cleaned.compareAndSet(last, minute)) {
            windows.values().removeIf(w -> w.minute < minute);
        }
        var window = windows.compute(address,
                (key, current) -> current == null || current.minute != minute ? new Window(minute) : current);
        if (window.count.incrementAndGet() > limit) {
            long remaining = MINUTE - Math.floorMod(now, MINUTE);
            throw new ApiException(Api.Error.TOO_MANY_REQUESTS,
                    Map.of("seconds", Long.toString((remaining + 999) / 1000)));
        }
    }

    int size() {
        return windows.size();
    }

}
