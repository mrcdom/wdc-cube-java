package br.com.wdc.store.view.remote.shell.probe;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.store.view.remote.shell.probe.store.presentation.BrowserPresenterClient;
import br.com.wdc.store.view.remote.shell.probe.store.presentation.CartPresenterClient;
import br.com.wdc.store.view.remote.shell.probe.store.presentation.HomePresenterClient;
import br.com.wdc.store.view.remote.shell.probe.store.presentation.LoginPresenterClient;
import br.com.wdc.store.view.remote.shell.probe.store.presentation.ProductPresenterClient;
import br.com.wdc.store.view.remote.shell.probe.store.presentation.ProductsPanelPresenterClient;

/**
 * Measures the concurrent serving capacity of the Host/Shell server.
 *
 * <h3>Phases</h3>
 * <ol>
 *   <li><b>Warmup</b> — opens N sessions, signs in on all of them, runs the worker cycle a few times in each.
 *       Warms up the JIT and the caches before measuring.</li>
 *   <li><b>Sustained load</b> — all N sessions run the worker loop
 *       simultaneously for {@code holdSeconds} seconds. The workers are
 *       coordinated by a {@link CountDownLatch} so they exit together.</li>
 *   <li><b>Report</b> — aggregates the latency histogram, throughput, errors and server
 *       heap. The heap is sampled every 5 s on a separate thread.</li>
 * </ol>
 *
 * <h3>Send mode</h3>
 * <ul>
 *   <li><b>fire-and-wait (default)</b> — each worker waits for the response before
 *       sending the next request. The total throughput reflects the server's real
 *       capacity for the observed RTT.</li>
 *   <li><b>fixed-rate</b> — each worker sends at most {@code ratePerSession} req/s,
 *       regardless of the RTT. Finds the saturation point.
 *       Enabled with the argument {@code --mode=rate:<req/s-per-session>} (e.g. {@code --mode=rate:2}).</li>
 * </ul>
 *
 * <h3>Worker loop</h3>
 * Each session goes around the store as a user does — clicking, and going back in the history — and each step is one
 * request:
 * <ol>
 *   <li>Click a product in the products panel → Product detail</li>
 *   <li>Back (history, event {@code -2}, to the signed address the host sent before) → Products</li>
 *   <li>Click the cart → Cart (lists the cart items)</li>
 *   <li>Click "back to products" in the cart → Products</li>
 * </ol>
 * No step reloads the page (event {@code -1}, which draws every view again, whole): what each step costs is what a
 * user's click costs.
 *
 * <h3>Prerequisites</h3>
 * <ul>
 *   <li>Host running at {@code http://localhost:8080} with {@code server.devMode=true}</li>
 *   <li>{@code server.sessionTtlSeconds} ≥ {@code holdSeconds} + 60 s to avoid expiration during the test</li>
 *   <li>User {@code admin/admin} exists (database in the post-DBReset state), with products in the panel</li>
 *   <li>H2 in TCP (external) mode to isolate the database heap</li>
 * </ul>
 *
 * <h3>Recommended server JVM configuration</h3>
 * <pre>
 *   -Xms4g -Xmx10g
 *   -XX:+UseZGC -XX:+ZGenerational
 *   -XX:SoftMaxHeapSize=9g
 *   -XX:ZCollectionInterval=5
 *   -XX:MaxMetaspaceSize=512m
 *   -XX:ReservedCodeCacheSize=256m
 * </pre>
 *
 * <h3>Running</h3>
 * <pre>
 *   mvn exec:java -pl ...remote.shell.probe-client \
 *     -Dexec.mainClass=br.com.wdc.store.view.remote.shell.probe.ConcurrentThroughputScenario \
 *     [-Dexec.args="http://localhost:8080 500 30 [--mode=rate:2]"]
 *
 *   Arguments : &lt;serverUrl&gt; &lt;sessions&gt; &lt;holdSeconds&gt; [--mode=rate:&lt;req/s&gt;]
 *   Defaults   : http://localhost:8080  100  30
 * </pre>
 */
public class ConcurrentThroughputScenario {

    static final PrintStream out = System.out; // NOSONAR
    static final PrintStream err = System.err; // NOSONAR

    private static final int DEFAULT_SESSIONS    = 100;
    private static final int DEFAULT_HOLD_SECS   = 30;
    private static final int HEAP_SAMPLE_SECS    = 5;

    /**
     * Latency histogram buckets (upper bound in ms, inclusive).
     * The last bucket captures everything above the previous bound.
     */
    private static final int[] LATENCY_BUCKETS_MS = { 5, 10, 20, 50, 100, 200, 500, 1000, 5000 };

    // :: Entry point

    public static void main(String[] args) throws Exception {
        String serverUrl  = args.length > 0 ? args[0] : "http://localhost:8080";
        int    sessions   = args.length > 1 ? Integer.parseInt(args[1]) : DEFAULT_SESSIONS;
        int    holdSecs   = args.length > 2 ? Integer.parseInt(args[2]) : DEFAULT_HOLD_SECS;

        // --mode=rate:<req/s-per-session>  or "fire-and-wait" (default)
        double ratePerSession = 0; // 0 = fire-and-wait
        for (String arg : args) {
            if (arg.startsWith("--mode=rate:")) {
                ratePerSession = Double.parseDouble(arg.substring("--mode=rate:".length()));
            }
        }

        String modeLabel = ratePerSession > 0
                ? String.format("fixed-rate (%.1f req/s per session)", ratePerSession)
                : "fire-and-wait";

        out.println("╔════════════════════════════════════════════════════════════════╗");
        out.println("║           ConcurrentThroughputScenario — Host/Shell            ║");
        out.println("╠════════════════════════════════════════════════════════════════╣");
        out.printf ("║  Server   : %-50s ║%n", serverUrl);
        out.printf ("║  Sessions : %-50d ║%n", sessions);
        out.printf ("║  Hold     : %-50s ║%n", holdSecs + " s");
        out.printf ("║  Mode     : %-50s ║%n", modeLabel);
        out.println("╚════════════════════════════════════════════════════════════════╝");
        out.println();

        new ConcurrentThroughputScenario().run(serverUrl, sessions, holdSecs, ratePerSession);
    }

    // :: Core

    public void run(String serverUrl, int sessions, int holdSecs, double ratePerSession)
            throws Exception {

        // ── Phase 1: Warmup ───────────────────────────────────────────────────
        out.printf("[warmup] Opening %d sessions and warming up (sign-in + a few cycles)...%n", sessions);
        List<HostClient> clients = new ArrayList<>(sessions);
        try {
            for (int i = 0; i < sessions; i++) {
                clients.add(openWarmedSession(serverUrl));
                if ((i + 1) % 50 == 0) {
                    out.printf("  ... %d/%d ready%n", i + 1, sessions);
                }
            }
        } catch (Exception e) {
            out.printf("[error] Warmup failed after %d sessions: %s%n", clients.size(), e.getMessage());
            closeAll(clients);
            return;
        }
        out.printf("[warmup] %d sessions ready.%n%n", sessions);

        // ── Phase 2: Sustained load ───────────────────────────────────────────
        var metrics = new Metrics();
        var startGun = new CountDownLatch(1);
        var stop     = new AtomicBoolean(false);

        // Heap sampler (runs during sustained phase)
        var heapSampler = Thread.ofVirtual().start(() ->
                sampleHeapLoop(serverUrl, metrics, stop));

        // Worker threads (one virtual thread per session)
        var workersDone = new CountDownLatch(sessions);
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var client : clients) {
                final double rate = ratePerSession;
                exec.submit(() -> {
                    try {
                        startGun.await();
                        if (rate > 0) {
                            runFixedRate(client, metrics, stop, rate);
                        } else {
                            runFireAndWait(client, metrics, stop);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        workersDone.countDown();
                    }
                    return null;
                });
            }

            out.printf("[load] Starting sustained load (%d s)...%n", holdSecs);
            long startMs = System.currentTimeMillis();
            startGun.countDown(); // fire!

            // Live progress loop
            long nextReport = startMs + HEAP_SAMPLE_SECS * 1000L;
            long elapsed = 0;
            while ((elapsed = System.currentTimeMillis() - startMs) < holdSecs * 1000L) {
                if (System.currentTimeMillis() >= nextReport) {
                    printLive(metrics, elapsed, sessions);
                    nextReport += HEAP_SAMPLE_SECS * 1000L;
                }
                Thread.sleep(500);
            }

            stop.set(true);
            workersDone.await();
            heapSampler.join(10_000);
        } finally {
            closeAll(clients);
        }

        // ── Phase 3: Report ───────────────────────────────────────────────────
        long totalMs = metrics.totalDurationMs();
        printReport(metrics, sessions, holdSecs, ratePerSession, totalMs);
    }

    // :: Worker loops

    /**
     * Fire-and-wait: each step waits for the server response before proceeding.
     * Represents a user interaction pace driven by server RTT.
     */
    private static void runFireAndWait(HostClient client, Metrics metrics, AtomicBoolean stop) {
        while (!stop.get()) {
            try {
                runCycle(client, metrics, stop);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                metrics.recordError();
                recover(client);
            }
        }
    }

    /**
     * Fixed-rate: each session targets {@code ratePerSession} req/s.
     * If the server is slower than the target rate, requests queue up and latency rises.
     */
    private static void runFixedRate(HostClient client, Metrics metrics,
                                     AtomicBoolean stop, double ratePerSession) {
        long intervalNs = (long) (1_000_000_000.0 / ratePerSession);
        long nextDeadline = System.nanoTime();
        while (!stop.get()) {
            long now = System.nanoTime();
            if (now < nextDeadline) {
                long sleepNs = nextDeadline - now;
                try {
                    Thread.sleep(sleepNs / 1_000_000, (int)(sleepNs % 1_000_000));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            nextDeadline += intervalNs;
            try {
                runCycle(client, metrics, stop);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                metrics.recordError();
                recover(client);
            }
        }
    }

    // :: Worker steps

    /** One worker cycle: the four steps, each timed as one request. */
    private static void runCycle(HostClient client, Metrics metrics, AtomicBoolean stop) throws Exception {
        var products = client.uri(); // the signed address of the products page, to go back to
        timed(metrics, () -> openFirstProduct(client));
        if (stop.get()) return;
        timed(metrics, () -> client.navigate(products));
        if (stop.get()) return;
        timed(metrics, () -> home(client).onOpenCart());
        if (stop.get()) return;
        timed(metrics, () -> CartPresenterClient.getFirst(client)
                .orElseThrow(() -> new IllegalStateException("the cart is not shown"))
                .onOpenProducts());
    }

    /** Clicks the first product of the products panel. */
    private static void openFirstProduct(HostClient client) throws Exception {
        var panel = ProductsPanelPresenterClient.getFirst(client)
                .orElseThrow(() -> new IllegalStateException("the products panel is not shown"));
        var products = panel.products();
        if (products.isEmpty()) {
            throw new IllegalStateException("the products panel has no products");
        }
        panel.onOpenProduct(((Number) products.get(0).get("id")).longValue());
    }

    private static HomePresenterClient home(HostClient client) {
        return HomePresenterClient.getFirst(client)
                .orElseThrow(() -> new IllegalStateException("the home is not shown"));
    }

    /** After a failed step, back to the products panel, where a cycle starts. */
    private static void recover(HostClient client) {
        try {
            var cart = CartPresenterClient.getFirst(client);
            if (cart.isPresent()) {
                cart.get().onOpenProducts();
            } else {
                var product = ProductPresenterClient.getFirst(client);
                if (product.isPresent()) {
                    product.get().onOpenProducts();
                }
            }
        } catch (Exception ignored) {
            // the next cycle fails again and counts it
        }
    }

    @FunctionalInterface
    private interface Step {
        void run() throws Exception;
    }

    private static void timed(Metrics metrics, Step step) throws Exception {
        long t0 = System.nanoTime();
        step.run();
        metrics.record((System.nanoTime() - t0) / 1_000_000);
    }

    // :: Warmup

    private static HostClient openWarmedSession(String serverUrl) throws Exception {
        var client = HostClient.connect(serverUrl);
        try {
            client.awaitResponse();
            var root = BrowserPresenterClient.get(client).root();
            root.pageAs(LoginPresenterClient.class).onEnter("admin", "admin");
            // the sign-in answers at once and navigates once the credentials are checked: wait for the products
            client.awaitUntil(() -> ProductsPanelPresenterClient.getFirst(client)
                    .map(panel -> !panel.products().isEmpty())
                    .orElse(false));
            // a few cycles to warm up the presenter tree
            var discard = new Metrics();
            var never = new AtomicBoolean(false);
            for (int i = 0; i < 3; i++) {
                runCycle(client, discard, never);
            }
            return client;
        } catch (Exception e) {
            try { client.close(); } catch (Exception ignored) {}
            throw e;
        }
    }

    // :: Heap sampling

    private static void sampleHeapLoop(String serverUrl, Metrics metrics, AtomicBoolean stop) {
        var http = java.net.http.HttpClient.newHttpClient();
        while (!stop.get()) {
            try {
                Thread.sleep(HEAP_SAMPLE_SECS * 1000L);
                if (stop.get()) break;
                var req = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(serverUrl + "/__dev/heap"))
                        .GET().build();
                var resp = http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200) {
                    long used = extractLong(resp.body(), "usedBytes");
                    if (used > 0) metrics.recordHeap(used);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
                // heap sampling is best-effort
            }
        }
    }

    // :: Output

    private static void printLive(Metrics metrics, long elapsedMs, int sessions) {
        long reqs  = metrics.totalRequests();
        long errs  = metrics.totalErrors();
        double thr = reqs / (elapsedMs / 1000.0);
        long p50   = metrics.percentile(50);
        long p99   = metrics.percentile(99);
        long heap  = metrics.lastHeap();
        String heapStr = heap > 0 ? formatBytes(heap) : "n/a";
        out.printf("[live] %3ds | req: %,7d | err: %,4d | thr: %,6.0f req/s | p50: %4d ms | p99: %5d ms | heap: %s%n",
                elapsedMs / 1000, reqs, errs, thr, p50, p99, heapStr);
    }

    private static void printReport(Metrics metrics, int sessions, int holdSecs,
                                    double ratePerSession, long totalMs) {
        long   total   = metrics.totalRequests();
        long   errors  = metrics.totalErrors();
        double thr     = total / (holdSecs);
        long   p50     = metrics.percentile(50);
        long   p75     = metrics.percentile(75);
        long   p95     = metrics.percentile(95);
        long   p99     = metrics.percentile(99);
        long   pMax    = metrics.maxLatency();
        long   heapPeak = metrics.peakHeap();
        String modeStr  = ratePerSession > 0
                ? String.format("fixed-rate %.1f req/s/session", ratePerSession)
                : "fire-and-wait";

        out.println();
        out.println("══════════════════════════════════════════════════════════════════════");
        out.println("  RESULT");
        out.println("══════════════════════════════════════════════════════════════════════");
        out.printf ("  Sessions       : %d%n", sessions);
        out.printf ("  Hold           : %d s%n", holdSecs);
        out.printf ("  Mode           : %s%n", modeStr);
        out.printf ("  Total requests : %,d%n", total);
        out.printf ("  Errors         : %,d (%.2f%%)%n", errors, total > 0 ? errors * 100.0 / total : 0.0);
        out.println();
        out.printf ("  Throughput     : %,.0f req/s%n", thr);
        out.println();
        out.println("  Latency");
        out.printf ("    p50          : %,d ms%n", p50);
        out.printf ("    p75          : %,d ms%n", p75);
        out.printf ("    p95          : %,d ms%n", p95);
        out.printf ("    p99          : %,d ms%n", p99);
        out.printf ("    max          : %,d ms%n", pMax);
        out.println();
        if (heapPeak > 0) {
            out.printf ("  Heap peak      : %s%n", formatBytes(heapPeak));
        }
        out.println();
        out.println("  Latency distribution");
        out.printf ("  %-14s  %10s  %10s%n", "Bucket (ms)", "Count", "% of total");
        out.printf ("  %-14s  %10s  %10s%n", "──────────────", "──────────", "──────────");
        long[] hist = metrics.histogram();
        for (int i = 0; i < LATENCY_BUCKETS_MS.length; i++) {
            long count = hist[i];
            String label = (i == 0)
                    ? "<= " + LATENCY_BUCKETS_MS[i]
                    : LATENCY_BUCKETS_MS[i - 1] + "–" + LATENCY_BUCKETS_MS[i];
            out.printf("  %-14s  %,10d  %9.1f%%%n",
                    label, count, total > 0 ? count * 100.0 / total : 0.0);
        }
        long overflow = hist[LATENCY_BUCKETS_MS.length];
        out.printf("  %-14s  %,10d  %9.1f%%%n",
                "> " + LATENCY_BUCKETS_MS[LATENCY_BUCKETS_MS.length - 1],
                overflow, total > 0 ? overflow * 100.0 / total : 0.0);
        out.println("══════════════════════════════════════════════════════════════════════");
    }

    // :: Metrics

    /**
     * Thread-safe metrics accumulator using {@link LongAdder} for counters and
     * a lock-free histogram (one {@link LongAdder} per bucket).
     */
    static final class Metrics {

        private final LongAdder  requestCount = new LongAdder();
        private final LongAdder  errorCount   = new LongAdder();
        private final AtomicLong maxLatencyMs = new AtomicLong(0);
        private final AtomicLong lastHeapUsed = new AtomicLong(0);
        private final AtomicLong peakHeapUsed = new AtomicLong(0);
        private final long       startMs      = System.currentTimeMillis();

        // Histogram: one bucket per LATENCY_BUCKETS_MS entry + overflow bucket
        private final LongAdder[] hist = new LongAdder[LATENCY_BUCKETS_MS.length + 1];

        Metrics() {
            for (int i = 0; i < hist.length; i++) hist[i] = new LongAdder();
        }

        void record(long latencyMs) {
            requestCount.increment();
            // update max lock-free
            long cur;
            do { cur = maxLatencyMs.get(); }
            while (latencyMs > cur && !maxLatencyMs.compareAndSet(cur, latencyMs));
            // histogram
            int bucket = hist.length - 1; // overflow
            for (int i = 0; i < LATENCY_BUCKETS_MS.length; i++) {
                if (latencyMs <= LATENCY_BUCKETS_MS[i]) { bucket = i; break; }
            }
            hist[bucket].increment();
        }

        void recordError() { errorCount.increment(); }

        void recordHeap(long bytes) {
            lastHeapUsed.set(bytes);
            long cur;
            do { cur = peakHeapUsed.get(); }
            while (bytes > cur && !peakHeapUsed.compareAndSet(cur, bytes));
        }

        long totalRequests()  { return requestCount.sum(); }
        long totalErrors()    { return errorCount.sum(); }
        long maxLatency()     { return maxLatencyMs.get(); }
        long lastHeap()       { return lastHeapUsed.get(); }
        long peakHeap()       { return peakHeapUsed.get(); }
        long totalDurationMs(){ return System.currentTimeMillis() - startMs; }

        long[] histogram() {
            return Arrays.stream(hist).mapToLong(LongAdder::sum).toArray();
        }

        /** Approximate percentile from the histogram buckets. */
        long percentile(int pct) {
            long total = totalRequests();
            if (total == 0) return 0;
            long target = (long) Math.ceil(total * pct / 100.0);
            long cum = 0;
            for (int i = 0; i < LATENCY_BUCKETS_MS.length; i++) {
                cum += hist[i].sum();
                if (cum >= target) return LATENCY_BUCKETS_MS[i];
            }
            return maxLatencyMs.get();
        }
    }

    // :: Utilities

    private static void closeAll(List<HostClient> clients) {
        for (var c : clients) {
            try { c.close(); } catch (Exception ignored) {}
        }
        clients.clear();
    }

    private static long extractLong(String json, String key) {
        int idx = json.indexOf(key);
        if (idx < 0) return -1;
        String after = json.substring(idx + key.length()).replaceAll("[^0-9]", " ").trim();
        String[] parts = after.split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return -1;
        try { return Long.parseLong(parts[0]); } catch (NumberFormatException e) { return -1; }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
