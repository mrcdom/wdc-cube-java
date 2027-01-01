package br.com.wdc.framework.api.server;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import br.com.wdc.framework.api.ActionProgress;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

/**
 * The tasks of the actions that report how far they got, asked over REST with {@value Api#PREFER_HEADER}:
 * {@value Api#RESPOND_ASYNC}: the action runs on the server's scheduler, and its client follows it under
 * {@value Api#TASKS_ROUTE}.
 * <ul>
 * <li>The request is answered at once, {@code 202}, with {@code Location: /tasks/<id>} and
 * {@code {"task": "<id>", "progress": null}}.</li>
 * <li>{@code GET /tasks/<id>} answers {@code 202} with the last report while it runs, then the action's own answer, as
 * the request would have been answered without the preference, for {@link #KEPT} after it is done.</li>
 * <li>{@code DELETE /tasks/<id>} says it is no longer wanted: the implementation's {@code wanted()} turns
 * {@code false}, and a task already done is dropped.</li>
 * </ul>
 * A task is its owner's, as a write's kept answer is (the user and the client's id, or the client's id alone; a public
 * action's task is its client's, whatever token follows it): another owner, or a task no longer kept, is {@code 404}.
 * A user (or, signed out, a client) holds at most {@link #KEPT_PER_USER} tasks, running or with an answer not read yet,
 * whatever client ids it gives, and the instance at most {@link #MAX_TASKS}: a task whose answer is past
 * {@link #KEPT} counts for no one, whether the sweep has dropped it yet or not; with the instance full, the tasks read
 * or past their time are dropped first, and one more is refused, {@code 429}, only when none of them is left; no answer
 * not read and still kept is dropped for it. Once closed, a new task is refused, {@code 503}, and those running are no longer
 * wanted, and waited for a while. The tasks are in this instance's memory: an API client stays on one instance, as for
 * its kept answers, and a task does not survive its instance.
 */
public final class ApiTasks implements AutoCloseable {

    private static final Log LOG = Log.getLogger(ApiTasks.class);

    /** How long the answer of a task is kept once it is done. */
    public static final Duration KEPT = Duration.ofMinutes(2);

    /** How many tasks a user holds: running, or done with an answer not read yet. */
    public static final int KEPT_PER_USER = 4;

    /** How many tasks the instance holds. */
    public static final int MAX_TASKS = 10_000;

    /** How long {@link #close} waits for the tasks running. */
    static final Duration CLOSING = Duration.ofSeconds(5);

    private static final String JSON = "application/json";
    private static final Map<String, String> NO_STORE = Map.of("Cache-Control", "no-store");

    private final ScheduledExecutor scheduler;
    private final Duration kept;
    private final int maxTasks;
    private final Map<String, Task> tasks = new ConcurrentHashMap<>();
    private final Registration sweep;
    private boolean closed;

    /** @param scheduler where the tasks run, and where those no longer kept are dropped */
    public ApiTasks(ScheduledExecutor scheduler) {
        this(scheduler, KEPT);
    }

    /** @param kept how long an answer is kept; a test passes a short one */
    ApiTasks(ScheduledExecutor scheduler, Duration kept) {
        this(scheduler, kept, kept.dividedBy(2).isZero() ? kept : kept.dividedBy(2), MAX_TASKS);
    }

    /**
     * @param kept how long an answer is kept
     * @param sweepEvery how often those no longer kept are dropped; a test passes a long one, to see them before
     * @param maxTasks how many tasks the instance holds
     */
    ApiTasks(ScheduledExecutor scheduler, Duration kept, Duration sweepEvery, int maxTasks) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.kept = Objects.requireNonNull(kept, "kept");
        this.maxTasks = maxTasks;
        this.sweep = scheduler.scheduleWithFixedDelay(this::sweep, sweepEvery, sweepEvery);
    }

    /**
     * Refuses a new task from now on, tells those running they are no longer wanted, and waits for them up to
     * {@link #CLOSING}; stops dropping what is no longer kept.
     */
    @Override
    public void close() {
        synchronized (this) {
            closed = true;
        }
        sweep.remove();
        var until = System.nanoTime() + CLOSING.toNanos();
        for (var task : tasks.values()) {
            task.wanted = false;
        }
        for (var task : tasks.values()) {
            var left = until - System.nanoTime();
            if (left <= 0) {
                break;
            }
            try {
                task.done.await(left, TimeUnit.NANOSECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread()
                        .interrupt();
                return;
            }
        }
    }

    /**
     * Starts a task: {@code run} carries the action out with the task's sink and answers as the request would.
     *
     * @param owner who follows it: as a write's kept answer, or the client's alone for a public action's
     * @param user whose quota it counts in: the user signed in, or else the client
     * @param publicTask whether it is a public action's: then its client follows it, whatever token comes
     * @return {@code 202} with the task; {@code 429} when the user, or the instance, holds too many; {@code 503} once
     *         closed
     */
    ApiResponse start(String owner, String user, boolean publicTask, ActionProgress<?> reports,
            Function<ProgressSink<Object>, ApiResponse> run) {
        Task task;
        synchronized (this) {
            if (closed) {
                return ApiDispatcher.failureOf(new ApiException(Api.Error.UNAVAILABLE));
            }
            var now = System.nanoTime();
            var held = tasks.values()
                    .stream()
                    .filter(other -> other.user.equals(user) && isHeld(other, now))
                    .count();
            if (tasks.size() >= maxTasks) {
                tasks.values()
                        .removeIf(other -> !isHeld(other, now));
            }
            if (held >= KEPT_PER_USER || tasks.size() >= maxTasks) {
                return ApiDispatcher.failureOf(new ApiException(Api.Error.TOO_MANY_REQUESTS, Map.of("seconds", "1")));
            }
            task = new Task(UUID.randomUUID().toString(), owner, user, publicTask, reports);
            tasks.put(task.id, task);
        }
        try {
            scheduler.execute(() -> {
                ApiResponse answer;
                try {
                    answer = run.apply(task);
                } catch (RuntimeException | Error failure) {
                    LOG.error("The task " + task.id + " failed", failure);
                    answer = ApiDispatcher.failureOf(new ApiException(Api.Error.INTERNAL));
                }
                task.finish(answer);
            });
        } catch (RuntimeException refused) {
            // the scheduler is closed: the task never runs, and is not kept
            tasks.remove(task.id);
            task.done.countDown();
            return ApiDispatcher.failureOf(new ApiException(Api.Error.UNAVAILABLE));
        }
        var answer = running(task);
        var headers = new LinkedHashMap<>(answer.headers());
        headers.put("Location", Api.TASKS_ROUTE + "/" + task.id);
        headers.put("Preference-Applied", Api.RESPOND_ASYNC);
        return new ApiResponse(202, JSON, answer.body(), headers);
    }

    /** Whether {@code id} is a task of a public action, followed by its client alone; {@code false} for none. */
    boolean isPublic(String id) {
        var task = id == null ? null : tasks.get(id);
        return task != null && task.publicTask;
    }

    /** {@code GET /tasks/<id>}: the last report while it runs, then the action's answer, read. */
    ApiResponse follow(String owner, String id) {
        var task = taskOf(owner, id);
        var answer = task.answer;
        if (answer == null) {
            return running(task);
        }
        task.read = true;
        return answer;
    }

    /** {@code DELETE /tasks/<id>}: no longer wanted. */
    ApiResponse stop(String owner, String id) {
        var task = taskOf(owner, id);
        task.wanted = false;
        if (task.answer != null) {
            tasks.remove(id);
        }
        return new ApiResponse(204, null, new byte[0], NO_STORE);
    }

    /** How many tasks it holds, running or kept. */
    int size() {
        return tasks.size();
    }

    private Task taskOf(String owner, String id) {
        var task = id == null ? null : tasks.get(id);
        if (task != null && isPast(task, System.nanoTime())) {
            tasks.remove(id, task);
            task = null;
        }
        if (task == null || !task.owner.equals(owner)) {
            throw new ApiException(Api.Error.NOT_FOUND);
        }
        return task;
    }

    private static ApiResponse running(Task task) {
        var progress = task.progressJson;
        var json = "{\"task\":\"" + task.id + "\",\"progress\":" + (progress == null ? "null" : progress) + "}";
        return new ApiResponse(202, JSON, json.getBytes(StandardCharsets.UTF_8), NO_STORE);
    }

    private void sweep() {
        var now = System.nanoTime();
        tasks.values()
                .removeIf(task -> isPast(task, now));
    }

    /** Whether {@code task} still counts: running, or done with an answer not read and still kept. */
    private boolean isHeld(Task task, long now) {
        return task.answer == null || !task.read && !isPast(task, now);
    }

    /** Whether the answer of {@code task} is past the time it is kept. */
    private boolean isPast(Task task, long now) {
        return task.answer != null && now - task.finishedAt > kept.toNanos();
    }

    /** A task: its owner, its last report, whether it is still wanted, and its answer once it is done. */
    private static final class Task implements ProgressSink<Object> {

        final String id;
        final String owner;
        final String user;
        final boolean publicTask;
        final ActionProgress<Object> reports;
        final CountDownLatch done = new CountDownLatch(1);
        volatile String progressJson;
        volatile boolean wanted = true;
        volatile ApiResponse answer;
        volatile boolean read;
        volatile long finishedAt;

        @SuppressWarnings("unchecked")
        Task(String id, String owner, String user, boolean publicTask, ActionProgress<?> reports) {
            this.id = id;
            this.owner = owner;
            this.user = user;
            this.publicTask = publicTask;
            this.reports = (ActionProgress<Object>) reports;
        }

        @Override
        public void report(Object value) {
            var out = new JsonStreamWriter();
            reports.codec().write(out, value);
            this.progressJson = out.result();
        }

        @Override
        public boolean wanted() {
            return wanted;
        }

        void finish(ApiResponse answer) {
            this.finishedAt = System.nanoTime();
            this.answer = answer;
            this.done.countDown();
        }
    }

}
