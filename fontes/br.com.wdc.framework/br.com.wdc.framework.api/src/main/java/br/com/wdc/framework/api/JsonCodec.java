package br.com.wdc.framework.api;

import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;

/**
 * How a value of a request or an answer is written to JSON and read back, as a stream, without reflection: what lets
 * the contract of an API compile to the browser with TeaVM. The common ones are in {@link Codecs}; a type of the
 * contract keeps its own next to it.
 *
 * @param <T> the type of the value
 */
public interface JsonCodec<T> {

    /** Writes the value, which may be {@code null} (written as {@code null}). */
    void write(ExtensibleObjectOutput out, T value);

    /** Reads a value from the current position; {@code null} reads as {@code null}. */
    T read(ExtensibleObjectInput in);

}
