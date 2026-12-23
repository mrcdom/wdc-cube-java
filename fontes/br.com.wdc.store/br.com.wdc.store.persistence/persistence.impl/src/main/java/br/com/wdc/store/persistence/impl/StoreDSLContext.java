package br.com.wdc.store.persistence.impl;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.jooq.DSLContext;

/**
 * Holder of the WDC Store application's {@link DSLContext} (jOOQ).
 *
 * <p>
 * It belongs to the application — not to the framework — so that multiple applications on the same backend can point
 * to distinct {@code DSLContext}s/databases without colliding in a shared global holder. {@code framework.jooq} receives
 * this context by injection (via {@code JsonQueryBuilder.setDSLContextSupplier}).
 * </p>
 * <p>
 * What the repositories write with is {@link #current()}: the module's ({@link #BEAN}), or, inside {@link #over}, the
 * work's own, on its thread only.
 * </p>
 */
public final class StoreDSLContext {

    public static final AtomicReference<DSLContext> BEAN = new AtomicReference<>();

    private static final ThreadLocal<DSLContext> OVER = new ThreadLocal<>();

    private StoreDSLContext() {
        // NOOP
    }

    /** The context of this thread: the one {@link #over} gave, or the module's. */
    public static DSLContext current() {
        var over = OVER.get();
        return over != null ? over : BEAN.get();
    }

    /**
     * Runs {@code work} with {@code dsl} as this thread's context: the repositories it reaches write with it. What runs
     * on another thread meanwhile still writes with the module's.
     */
    public static <T> T over(DSLContext dsl, Supplier<T> work) {
        Objects.requireNonNull(dsl, "dsl");
        var before = OVER.get();
        OVER.set(dsl);
        try {
            return work.get();
        } finally {
            if (before != null) {
                OVER.set(before);
            } else {
                OVER.remove();
            }
        }
    }
}
