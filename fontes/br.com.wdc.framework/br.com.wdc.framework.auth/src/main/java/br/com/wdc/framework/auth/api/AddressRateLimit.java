package br.com.wdc.framework.auth.api;

import java.time.Clock;
import java.util.Map;
import java.util.function.IntSupplier;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.concurrent.PerMinuteLimit;

/**
 * Limits the sign-in actions (challenge, sign-in, resume, renew) per client address and minute: they are public — no
 * token yet —, and a password guessed by brute force goes through here. Fixed window per clock minute; above the
 * limit, {@link Api.Error#TOO_MANY_REQUESTS} with the seconds until the minute turns ({@code seconds}).
 * <p>
 * Over REST and from a remote view alike: a call in the same process counts the address its application gives (a
 * remote view's socket's, the last one's after it closed), and one with no address (an application with no client
 * elsewhere) is held by the per-account limit alone ({@code LoginThrottle}). The count is per instance, in memory:
 * with N instances, an address gets up to N times the limit. The address is the client's, as the host resolves it.
 */
final class AddressRateLimit {

    private final PerMinuteLimit limit;

    /** @param perMinute the limit, read on each count; {@code <= 0}: no limit */
    AddressRateLimit(IntSupplier perMinute, Clock clock) {
        this.limit = new PerMinuteLimit(perMinute, clock);
    }

    /** Counts a call from {@code address}; none in the same process ({@code null}). */
    void check(String address) {
        var seconds = this.limit.count(address);
        if (seconds > 0) {
            throw new ApiException(Api.Error.TOO_MANY_REQUESTS, Map.of("seconds", Long.toString(seconds)));
        }
    }

    int size() {
        return this.limit.size();
    }

}
