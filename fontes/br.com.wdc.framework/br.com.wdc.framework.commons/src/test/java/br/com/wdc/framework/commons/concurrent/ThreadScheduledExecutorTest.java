package br.com.wdc.framework.commons.concurrent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Test;

/** The scheduler a server makes for the background work: it runs, cancels and stops. */
public class ThreadScheduledExecutorTest {

    private final ThreadScheduledExecutor scheduler = ThreadScheduledExecutor.ofVirtualThreads("test");

    @After
    public void close() {
        this.scheduler.close();
    }

    @Test
    public void aCommand_runsOnAVirtualThreadNamedAfterTheScheduler() throws InterruptedException {
        var thread = new AtomicReference<Thread>();
        var ran = new CountDownLatch(1);

        this.scheduler.execute(() -> {
            thread.set(Thread.currentThread());
            ran.countDown();
        });

        assertTrue(ran.await(5, TimeUnit.SECONDS));
        assertTrue(thread.get()
                .isVirtual());
        assertTrue(thread.get()
                .getName()
                .startsWith("test-"));
    }

    @Test
    public void aDelayedCommand_runsAfterItsDelay() throws InterruptedException {
        var ran = new CountDownLatch(1);
        long start = System.nanoTime();

        this.scheduler.schedule(ran::countDown, Duration.ofMillis(50));

        assertTrue(ran.await(5, TimeUnit.SECONDS));
        assertTrue(System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(50));
    }

    @Test
    public void aRemovedRegistration_runsNoMore() throws InterruptedException {
        var runs = new AtomicInteger();
        var twice = new CountDownLatch(2);

        var registration = this.scheduler.scheduleAtFixedRate(() -> {
            runs.incrementAndGet();
            twice.countDown();
        }, Duration.ZERO, Duration.ofMillis(10));
        assertTrue(twice.await(5, TimeUnit.SECONDS));
        registration.remove();
        Thread.sleep(20); // a run already started ends
        int afterRemoval = runs.get();
        Thread.sleep(60);

        assertEquals(afterRemoval, runs.get());
    }

    @Test
    public void closed_runsNothingAndTakesNothing() throws InterruptedException {
        var runs = new AtomicInteger();
        this.scheduler.scheduleWithFixedDelay(runs::incrementAndGet, Duration.ofMillis(30), Duration.ofMillis(30));

        this.scheduler.close();
        Thread.sleep(80);

        assertTrue(this.scheduler.isClosed());
        assertEquals(0, runs.get());
        assertThrows(RejectedExecutionException.class, () -> this.scheduler.execute(runs::incrementAndGet));
    }

    @Test
    public void open_isNotClosed() {
        assertFalse(this.scheduler.isClosed());
    }
}
