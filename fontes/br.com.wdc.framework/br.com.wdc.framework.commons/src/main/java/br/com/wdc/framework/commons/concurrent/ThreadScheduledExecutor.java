package br.com.wdc.framework.commons.concurrent;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.function.ThrowingRunnable;

/**
 * The {@link ScheduledExecutor} of a server: a {@link ScheduledExecutorService} runs what is scheduled. It runs the
 * framework's background work (the remote sessions' flush and expiry, the notices to every live view, the eviction of
 * expired sessions), which receives it from the server that made it.
 *
 * <pre>
 * var scheduler = ThreadScheduledExecutor.ofVirtualThreads("background");
 * cleanUp.push(scheduler::close);
 * </pre>
 *
 * <p>
 * Removing a registration cancels the task: it runs no more, and a run in progress is not interrupted (a flush cut in
 * the middle of a socket's write would leave it half written). A periodic task never overlaps itself: a run that takes
 * longer than its period makes the next one late. {@link #close()} stops the service: what was scheduled no longer
 * runs, a delayed task included, and a run in progress is waited for.
 * </p>
 */
public final class ThreadScheduledExecutor implements ScheduledExecutor, AutoCloseable {

    private final ScheduledExecutorService service;

    /** The threads of {@link #ofVirtualThreads}: a slow task leaves the others theirs. */
    static final int THREADS = 4;

    /**
     * Over {@code service}, which {@link #close()} stops. A {@link ScheduledThreadPoolExecutor} is set so that a
     * cancelled task leaves its queue and a delayed task does not run after {@link #close()}.
     */
    public ThreadScheduledExecutor(ScheduledExecutorService service) {
        this.service = Objects.requireNonNull(service, "service");
        if (service instanceof ScheduledThreadPoolExecutor pool) {
            pool.setRemoveOnCancelPolicy(true);
            pool.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
            pool.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        }
    }

    /**
     * Over a few virtual threads named {@code <name>-<n>}: the background work is short and waits mostly on I/O, and
     * a slow task (an expiry over a large table, a flush waiting for a session) holds up none of the others.
     */
    public static ThreadScheduledExecutor ofVirtualThreads(String name) {
        var threads = Thread.ofVirtual()
                .name(Objects.requireNonNull(name, "name") + "-", 0)
                .factory();
        return new ThreadScheduledExecutor(new ScheduledThreadPoolExecutor(THREADS, threads));
    }

    @Override
    public Registration execute(ThrowingRunnable command) {
        var future = this.service.schedule(command, 0, TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    @Override
    public Registration schedule(ThrowingRunnable command, Duration delay) {
        var future = this.service.schedule(command, delay.toMillis(), TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    @Override
    public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
        var future = this.service.scheduleAtFixedRate(command, initialDelay.toMillis(), period.toMillis(),
                TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    @Override
    public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
        var future = this.service.scheduleWithFixedDelay(command, initialDelay.toMillis(), delay.toMillis(),
                TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    /** Whether {@link #close()} ran. */
    public boolean isClosed() {
        return this.service.isShutdown();
    }

    /**
     * Stops the service: what was scheduled no longer runs, a delayed task included, and a run in progress is waited
     * for.
     */
    @Override
    public void close() {
        this.service.close();
    }
}
