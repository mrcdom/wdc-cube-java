package br.com.wdc.framework.api;

import java.time.Duration;

/**
 * How long a call of an action took.
 *
 * @param server what the server took to run the action, as it tells in {@value #SERVER_TIMING_HEADER}; in the same
 *               process, what the implementation took
 * @param total  from the request to its answer, as the caller saw it: the server's time, the network's and the
 *               renewal of an expired token
 */
public record ApiTiming(Duration server, Duration total) {

    /** The header the server tells its time in ({@code Server-Timing: action;dur=12.345}, in milliseconds). */
    public static final String SERVER_TIMING_HEADER = "Server-Timing";

    /** The metric of {@value #SERVER_TIMING_HEADER} that holds the action's time. */
    public static final String SERVER_TIMING_METRIC = "action";

    /** No time: what a call that was not made gives. */
    public static final ApiTiming NONE = new ApiTiming(Duration.ZERO, Duration.ZERO);

    /** The value of {@value #SERVER_TIMING_HEADER} for {@code server}, to the microsecond: {@code action;dur=12.345}. */
    public static String serverTimingOf(Duration server) {
        var micros = Math.round(server.toNanos() / 1_000.0);
        var fraction = Long.toString(1_000 + micros % 1_000).substring(1);
        return SERVER_TIMING_METRIC + ";dur=" + (micros / 1_000) + "." + fraction;
    }

    /**
     * The action's time in a {@value #SERVER_TIMING_HEADER} value ({@code action;dur=12.345}, among other metrics);
     * {@link Duration#ZERO} when it is not there.
     */
    public static Duration serverOf(String serverTiming) {
        if (serverTiming == null) {
            return Duration.ZERO;
        }
        for (var metric : serverTiming.split(",")) {
            var parts = metric.trim().split(";");
            if (!parts[0].trim().equals(SERVER_TIMING_METRIC)) {
                continue;
            }
            for (int i = 1; i < parts.length; i++) {
                var param = parts[i].trim();
                if (param.startsWith("dur=")) {
                    try {
                        return Duration.ofNanos(Math.round(Double.parseDouble(param.substring(4)) * 1_000_000));
                    } catch (NumberFormatException notANumber) {
                        return Duration.ZERO;
                    }
                }
            }
        }
        return Duration.ZERO;
    }
}
