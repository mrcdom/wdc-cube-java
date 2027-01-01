package br.com.wdc.framework.commons.concurrent;

import java.util.Objects;
import java.util.function.Function;

/**
 * Where a long piece of work reports how far it got, and asks whether its result is still wanted. Safe to use from any
 * thread; what gets the reports decides what becomes of them (a presenter's delivery applies the newest in a turn of
 * its own).
 *
 * @param <P> what the work reports
 */
@FunctionalInterface
public interface ProgressSink<P> {

    /** Reports {@code value}. */
    void report(P value);

    /**
     * Whether the result is still wanted: {@code false} once whoever waits for it no longer does. Long work checks it
     * and may stop early.
     */
    default boolean wanted() {
        return true;
    }

    /**
     * Whether someone listens to the reports: {@code false} for {@link #none()}, so the work need not ask for them (a
     * call over REST then waits for its answer, with no task).
     */
    default boolean listens() {
        return true;
    }

    /**
     * A sink that takes values of another kind and reports them here, each turned by {@code map}; it is wanted while
     * this one is.
     */
    default <Q> ProgressSink<Q> from(Function<? super Q, ? extends P> map) {
        Objects.requireNonNull(map, "map");
        var target = this;
        return new ProgressSink<>() {
            @Override
            public void report(Q value) {
                target.report(map.apply(value));
            }

            @Override
            public boolean wanted() {
                return target.wanted();
            }

            @Override
            public boolean listens() {
                return target.listens();
            }
        };
    }

    /** A sink nobody listens to: it drops every report, and the result is always wanted. */
    @SuppressWarnings("unchecked")
    static <P> ProgressSink<P> none() {
        return (ProgressSink<P>) Nobody.INSTANCE;
    }

    /** What {@link #none()} gives. */
    final class Nobody implements ProgressSink<Object> {

        static final Nobody INSTANCE = new Nobody();

        private Nobody() {
        }

        @Override
        public void report(Object value) {
            // nobody listens
        }

        @Override
        public boolean listens() {
            return false;
        }
    }

}
