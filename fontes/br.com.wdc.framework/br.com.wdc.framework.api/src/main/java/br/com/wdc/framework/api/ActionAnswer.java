package br.com.wdc.framework.api;

import java.util.List;
import java.util.Objects;

/**
 * The answer of an action: the codec its body is read with, and its type, for the API's description.
 *
 * @param <B> the type of the body: {@code Void} for none, {@code byte[]} for bytes
 */
public final class ActionAnswer<B> {

    private final JsonCodec<B> codec;
    private final ApiType type;

    private ActionAnswer(JsonCodec<B> codec, ApiType type) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.type = Objects.requireNonNull(type, "type");
    }

    /** A JSON body of {@code type}, always there: an answer without one is the server's mistake. */
    public static <B> ActionAnswer<B> of(JsonCodec<B> codec, Class<B> type) {
        return new ActionAnswer<>(codec, ApiType.of(type));
    }

    /** A JSON body of {@code type} that may be absent ({@code 204}): read as {@code null}. */
    public static <B> ActionAnswer<B> optional(JsonCodec<B> codec, Class<B> type) {
        return new ActionAnswer<>(Codecs.nullable(codec), ApiType.of(type));
    }

    /** A JSON list of {@code type}, each element read with {@code item}. */
    public static <E> ActionAnswer<List<E>> listOf(JsonCodec<E> item, Class<E> type) {
        return new ActionAnswer<>(Codecs.listOf(item), ApiType.listOf(type));
    }

    /** Bytes ({@link Codecs#BYTES}), not JSON: {@code application/octet-stream}. */
    public static ActionAnswer<byte[]> bytes() {
        return new ActionAnswer<>(Codecs.BYTES, ApiType.of(byte[].class));
    }

    /** No body ({@link Codecs#VOID}): {@code 204 No Content}. */
    public static ActionAnswer<Void> none() {
        return new ActionAnswer<>(Codecs.VOID, ApiType.of(Void.class));
    }

    /** The codec of the body. */
    public JsonCodec<B> codec() {
        return codec;
    }

    /** The type of the body. */
    public ApiType type() {
        return type;
    }

    /** Whether the body is bytes, not JSON. */
    public boolean isBytes() {
        return codec == Codecs.BYTES;
    }

    /** Whether there is no body. */
    public boolean isNone() {
        return codec == Codecs.VOID;
    }

    /** Whether the body may be absent: then it reads as {@code null}. */
    public boolean isOptional() {
        return codec instanceof Codecs.Nullable<?>;
    }

}
