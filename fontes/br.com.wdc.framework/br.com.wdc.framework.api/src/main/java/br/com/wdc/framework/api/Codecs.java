package br.com.wdc.framework.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.commons.serialization.SerializationToken;

/** The codecs of the common values, and what builds the codec of a list or of an enum. */
public final class Codecs {

    /** No value: an answer without a body. */
    public static final JsonCodec<Void> VOID = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Void value) {
            out.nullValue();
        }

        @Override
        public Void read(ExtensibleObjectInput in) {
            in.skipValue();
            return null;
        }
    };

    /**
     * Bytes that are the body itself, not JSON: an answer that is a file or an image. Over REST it travels as
     * {@code application/octet-stream}; inside JSON (a field), as Base64.
     */
    public static final JsonCodec<byte[]> BYTES = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, byte[] value) {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value);
            }
        }

        @Override
        public byte[] read(ExtensibleObjectInput in) {
            if (isNull(in)) {
                return null;
            }
            return java.util.Base64.getDecoder().decode(in.nextString());
        }
    };

    public static final JsonCodec<String> STRING = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, String value) {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value);
            }
        }

        @Override
        public String read(ExtensibleObjectInput in) {
            return isNull(in) ? null : in.nextString();
        }
    };

    public static final JsonCodec<Boolean> BOOLEAN = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Boolean value) {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value.booleanValue());
            }
        }

        @Override
        public Boolean read(ExtensibleObjectInput in) {
            return isNull(in) ? null : in.nextBoolean();
        }
    };

    public static final JsonCodec<Integer> INT = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Integer value) {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value.longValue());
            }
        }

        @Override
        public Integer read(ExtensibleObjectInput in) {
            return isNull(in) ? null : in.nextInt();
        }
    };

    public static final JsonCodec<Long> LONG = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Long value) {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value.longValue());
            }
        }

        @Override
        public Long read(ExtensibleObjectInput in) {
            return isNull(in) ? null : in.nextLong();
        }
    };

    public static final JsonCodec<Double> DOUBLE = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Double value) {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value.doubleValue());
            }
        }

        @Override
        public Double read(ExtensibleObjectInput in) {
            return isNull(in) ? null : in.nextDouble();
        }
    };

    /** A list of values of {@code item}; read as an unmodifiable list, {@code null} as {@code null}. */
    public static <T> JsonCodec<List<T>> listOf(JsonCodec<T> item) {
        return new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, List<T> value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginArray();
                for (var element : value) {
                    item.write(out, element);
                }
                out.endArray();
            }

            @Override
            public List<T> read(ExtensibleObjectInput in) {
                if (isNull(in)) {
                    return null;
                }
                var list = new ArrayList<T>();
                in.beginArray();
                while (in.hasNext()) {
                    list.add(item.read(in));
                }
                in.endArray();
                return Collections.unmodifiableList(list);
            }
        };
    }

    /**
     * An enum, by the name of its item. A name the reader does not know reads as {@code null}: a newer server may
     * answer with an item an older client does not have.
     */
    public static <E extends Enum<E>> JsonCodec<E> enumOf(Function<String, E> valueOf) {
        return new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, E value) {
                if (value == null) {
                    out.nullValue();
                } else {
                    out.value(value.name());
                }
            }

            @Override
            public E read(ExtensibleObjectInput in) {
                if (isNull(in)) {
                    return null;
                }
                var name = in.nextString();
                try {
                    return valueOf.apply(name);
                } catch (IllegalArgumentException unknown) {
                    return null;
                }
            }
        };
    }

    /**
     * The codec of a value that may be absent: an answer that may have no body reads as {@code null}
     * ({@link ActionAnswer#optional}).
     */
    public static <T> JsonCodec<T> nullable(JsonCodec<T> codec) {
        return codec instanceof Nullable<T> already ? already : new Nullable<>(codec);
    }

    /** A codec whose value may be absent. */
    public static final class Nullable<T> implements JsonCodec<T> {

        private final JsonCodec<T> codec;

        private Nullable(JsonCodec<T> codec) {
            this.codec = java.util.Objects.requireNonNull(codec, "codec");
        }

        @Override
        public void write(ExtensibleObjectOutput out, T value) {
            if (value == null) {
                out.nullValue();
            } else {
                codec.write(out, value);
            }
        }

        @Override
        public T read(ExtensibleObjectInput in) {
            return isNull(in) ? null : codec.read(in);
        }
    }

    /**
     * {@code value}, which a request must have: a field of a request's body missing, {@code null} or a blank text, is
     * {@link Api.Error#INVALID_INPUT}. A codec checks it both when it writes and when it reads.
     *
     * @param name the name of the field
     * @param what what the field belongs to, for the message ({@code "the credentials"})
     */
    public static <T> T required(T value, String name, String what) {
        if (value == null || (value instanceof String text && isBlank(text))) {
            throw new ApiException(Api.Error.INVALID_INPUT, "The field '" + name + "' of " + what + " is required",
                    java.util.Map.of());
        }
        return value;
    }

    /** Whether {@code text} holds nothing but white space, the no-break spaces included. */
    private static boolean isBlank(String text) {
        return text.codePoints()
                .allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    /** Whether the next value is {@code null}, which is then consumed. */
    public static boolean isNull(ExtensibleObjectInput in) {
        if (in.peek() == SerializationToken.NULL) {
            in.nextNull();
            return true;
        }
        return false;
    }

    private Codecs() {
        // prevent instantiation
    }

}
