package br.com.wdc.framework.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Duration;

import org.junit.Test;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.function.ThrowingRunnable;

/** The service evicts the expired rows on the scheduler it is given, and stops when it is closed. */
public class EvictionScheduleTest {

    /** Records what is scheduled at a fixed rate, and whether it was cancelled; runs nothing. */
    static final class RecordingScheduler implements ScheduledExecutor {

        int scheduled;
        Duration initialDelay;
        Duration period;
        boolean removed;

        @Override
        public Registration execute(ThrowingRunnable command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Registration schedule(ThrowingRunnable command, Duration delay) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
            this.scheduled++;
            this.initialDelay = initialDelay;
            this.period = period;
            return () -> this.removed = true;
        }

        @Override
        public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
            throw new UnsupportedOperationException();
        }
    }

    static final class NoUsers implements AuthUsers {

        @Override
        public AuthUser byLogin(String login) {
            return null;
        }

        @Override
        public AuthUser byId(long userId) {
            return null;
        }
    }

    private static AuthSettings settings(ScheduledExecutor scheduler) {
        return new AuthSettings(new NoUsers(), "a-secret-for-the-test-of-32-bytes-or-more", () -> {
            throw new AssertionError("no table is read");
        }, scheduler);
    }

    @Test
    public void theEviction_isScheduledHourly_onTheGivenScheduler() {
        var scheduler = new RecordingScheduler();

        new AuthenticationServiceImpl(settings(scheduler));

        assertEquals(1, scheduler.scheduled);
        assertEquals(Duration.ofMinutes(10), scheduler.initialDelay);
        assertEquals(Duration.ofHours(1), scheduler.period);
        assertFalse(scheduler.removed);
    }

    @Test
    public void closing_cancelsTheEviction() {
        var scheduler = new RecordingScheduler();
        var service = new AuthenticationServiceImpl(settings(scheduler));

        service.close();

        assertTrue(scheduler.removed);
    }

    @Test
    public void theSettings_needAScheduler() {
        var refused = assertThrows(NullPointerException.class, () -> settings(null));

        assertTrue(refused.getMessage()
                .startsWith("scheduler"));
    }
}
