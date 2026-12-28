package br.com.wdc.framework.api;

import java.util.Objects;

/**
 * What an action reports while it runs ({@link ApiAction.Reporting}): one JSON value per report, written and read with
 * its codec, which a task over REST carries ({@code {"task": "...", "progress": ...}}).
 *
 * @param <P> the type of a report
 */
public final class ActionProgress<P> {

    private final JsonCodec<P> codec;
    private final ApiType type;
    private final String doc;

    ActionProgress(JsonCodec<P> codec, ApiType type, String doc) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.type = Objects.requireNonNull(type, "type");
        this.doc = doc;
    }

    /** The codec of a report. */
    public JsonCodec<P> codec() {
        return codec;
    }

    /** The type of a report, for the API's description. */
    public ApiType type() {
        return type;
    }

    /** What it is, for the API's description; {@code null} for nothing said. */
    public String doc() {
        return doc;
    }

}
