package br.com.wdc.framework.commons.function;

import br.com.wdc.framework.commons.util.Rethrow;

/** An operation on three values that may throw, like {@link ThrowingBiConsumer} with one value more. */
@FunctionalInterface
public interface ThrowingTriConsumer<T, U, V> {

    default void accept(final T t, final U u, final V v) {
        try {
            this.acceptThrows(t, u, v);
        } catch (final Exception caught) {
            throw Rethrow.asRuntimeException(caught);
        }
    }

    @SuppressWarnings("java:S112")
    void acceptThrows(T t, U u, V v) throws Exception;
}
