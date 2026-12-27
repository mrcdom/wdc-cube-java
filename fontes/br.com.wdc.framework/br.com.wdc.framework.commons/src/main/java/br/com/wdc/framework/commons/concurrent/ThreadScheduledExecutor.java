package br.com.wdc.framework.commons.concurrent;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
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
 * Removing a registration cancels the task, interrupting a run in progress. {@link #close()} stops the service: what
 * was scheduled no longer runs, and a run in progress is waited for.
 * </p>
 */
public final class ThreadScheduledExecutor implements ScheduledExecutor, AutoCloseable {

    private final ScheduledExecutorService service;

    /** Over {@code service}, which {@link #close()} stops. */
    public ThreadScheduledExecutor(ScheduledExecutorService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    /**
     * Over one scheduling thread whose tasks run on virtual threads named {@code <name>-<n>}: the background work is
     * short and waits mostly on I/O.
     */
    public static ThreadScheduledExecutor ofVirtualThreads(String name) {
        var threads = Thread.ofVirtual()
                .name(Objects.requireNonNull(name, "name") + "-", 0)
                .factory();
        return new ThreadScheduledExecutor(Executors.newScheduledThreadPool(1, threads));
    }

    @Override
    public Registration execute(ThrowingRunnable command) {
        var future = this.service.schedule(command, 0, TimeUnit.MILLISECONDS);
        return () -> future.cancel(true);
    }

    @Override
    public Registration schedule(ThrowingRunnable command, Duration delay) {
        var future = this.service.schedule(command, delay.toMillis(), TimeUnit.MILLISECONDS);
        return () -> future.cancel(true);
    }

    @Override
    public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
        var future = this.service.scheduleAtFixedRate(command, initialDelay.toMillis(), period.toMillis(),
                TimeUnit.MILLISECONDS);
        return () -> future.cancel(true);
    }

    @Override
    public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
        var future = this.service.scheduleWithFixedDelay(command, initialDelay.toMillis(), delay.toMillis(),
                TimeUnit.MILLISECONDS);
        return () -> future.cancel(true);
    }

    /** Whether {@link #close()} ran. */
    public boolean isClosed() {
        return this.service.isShutdown();
    }

    /** Stops the service: what was scheduled no longer runs, and a run in progress is waited for. */
    @Override
    public void close() {
        this.service.close();
    }
}
