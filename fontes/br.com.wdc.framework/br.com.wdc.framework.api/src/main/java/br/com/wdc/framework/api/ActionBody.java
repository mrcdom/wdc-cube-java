package br.com.wdc.framework.api;

import java.util.Objects;

/**
 * The body of an action's request: one JSON value, written and read with its codec.
 *
 * @param <T> the type of the body
 */
public final class ActionBody<T> {

    private final JsonCodec<T> codec;
    private final ApiType type;
    private final String doc;

    ActionBody(JsonCodec<T> codec, ApiType type, String doc) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.type = Objects.requireNonNull(type, "type");
        this.doc = doc;
    }

    /** The codec of the body. */
    public JsonCodec<T> codec() {
        return codec;
    }

    /** The type of the body, for the API's description. */
    public ApiType type() {
        return type;
    }

    /** What it is, for the API's description; {@code null} for nothing said. */
    public String doc() {
        return doc;
    }

}
