package br.com.wdc.framework.api;

import java.util.LinkedHashMap;
import java.util.Map;

import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;

/**
 * The body of a failure over REST: {@code {"code": "purchase.INVALID_ITEM", "message": "...", "params": {...}}}, with
 * {@code params} only when the failure has them.
 *
 * @param code    the subject and the name of the item
 * @param message the message in English
 * @param params  the variable part of the failure, by name; empty when there is none
 */
public record ApiErrorBody(String code, String message, Map<String, String> params) {

    public static final JsonCodec<ApiErrorBody> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, ApiErrorBody value) {
            out.beginObject();
            out.name("code").value(value.code);
            out.name("message").value(value.message);
            if (value.params != null && !value.params.isEmpty()) {
                out.name("params").beginObject();
                for (var param : value.params.entrySet()) {
                    out.name(param.getKey()).value(param.getValue());
                }
                out.endObject();
            }
            out.endObject();
        }

        @Override
        public ApiErrorBody read(ExtensibleObjectInput in) {
            String code = null;
            String message = null;
            var params = new LinkedHashMap<String, String>();
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "code" -> code = Codecs.STRING.read(in);
                    case "message" -> message = Codecs.STRING.read(in);
                    case "params" -> {
                        if (!Codecs.isNull(in)) {
                            in.beginObject();
                            while (in.hasNext()) {
                                params.put(in.nextName(), Codecs.STRING.read(in));
                            }
                            in.endObject();
                        }
                    }
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new ApiErrorBody(code, message, params);
        }
    };

    /** The body of a failure. */
    public static ApiErrorBody of(ApiException failure) {
        return new ApiErrorBody(failure.code(), failure.getMessage(), failure.params());
    }

}
