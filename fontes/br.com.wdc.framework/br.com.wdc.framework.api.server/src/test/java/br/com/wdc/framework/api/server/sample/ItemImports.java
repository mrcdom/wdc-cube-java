package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** What {@link ItemImportImpl} shares with its test: the rows done, the gate it may wait at, and whether it stopped. */
public final class ItemImports {

    /** The rows imported so far. */
    public final AtomicInteger rowsDone = new AtomicInteger();

    /** Whether the implementation saw it was no longer wanted, and stopped. */
    public final AtomicBoolean stoppedUnwanted = new AtomicBoolean();

    /** What lets the implementation through, one row a value, while {@link #gated}. */
    public final LinkedBlockingQueue<Boolean> gate = new LinkedBlockingQueue<>();

    /** Whether the implementation waits at {@link #gate} before each row. */
    public volatile boolean gated;

    void awaitGate() {
        try {
            gate.take();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
