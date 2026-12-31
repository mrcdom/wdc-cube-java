package br.com.wdc.framework.cube;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

import br.com.wdc.framework.commons.lang.CoerceUtils;
import br.com.wdc.framework.commons.lang.IsoText;
import br.com.wdc.framework.commons.lang.SortTerm;
import br.com.wdc.framework.commons.lang.Spaces;

/**
 * One value an event reads from the form data a remote client sends with it: the name it goes by and how it decodes.
 * The scope declares it with the event ({@link Scope#eventOf(int, FormParam)}).
 */
public final class FormParam<T> {

    /** A whole number; an absent value and {@code ""} read as {@code null}, and a text that is none does not decode. */
    public static FormParam<Long> asLong(String name) {
        return of(name, value -> whole(value, CoerceUtils::asLong));
    }

    /** {@link #asLong}, within an {@code int}. */
    public static FormParam<Integer> asInt(String name) {
        return of(name, value -> whole(value, CoerceUtils::asInteger));
    }

    public static FormParam<String> asString(String name) {
        return of(name, CoerceUtils::asString);
    }

    /**
     * A day, as the view contract sends it ({@code 2026-12-29}; {@link IsoText}). An absent value, {@code null} and
     * {@code ""} read as {@code null}: none; a text that is no real day does not decode, since the typed sender sends
     * only a day or none.
     */
    public static FormParam<LocalDate> asDate(String name) {
        return of(name, value -> iso(value, IsoText::date, "day"));
    }

    /**
     * A moment of a day ({@code 2026-12-29T09:30:00}, its seconds optional). An absent value, {@code null} and
     * {@code ""} read as {@code null}; a text that is no moment does not decode.
     */
    public static FormParam<LocalDateTime> asDateTime(String name) {
        return of(name, value -> iso(value, IsoText::dateTime, "moment"));
    }

    /**
     * A time of day ({@code 09:30:00}, its seconds optional). An absent value, {@code null} and {@code ""} read as
     * {@code null}; a text that is no time does not decode.
     */
    public static FormParam<LocalTime> asTime(String name) {
        return of(name, value -> iso(value, IsoText::time, "time"));
    }

    /** The most of a client's text a failure to convert it repeats. */
    static final int QUOTED_MAX = 40;

    /** {@code text} in quotes, cut at {@link #QUOTED_MAX} characters: a log line does not carry what a client sent whole. */
    static String quoted(String text) {
        return text.length() <= QUOTED_MAX ? "'" + text + "'" : "'" + text.substring(0, QUOTED_MAX) + "…'";
    }

    /**
     * {@code value} read as a whole number by {@code read}; one that is none is refused quoted and cut, never with the
     * conversion's message, which carries the client's text whole.
     */
    private static <T> T whole(Object value, Function<Object, T> read) {
        try {
            return read.apply(value);
        } catch (NumberFormatException notWhole) {
            throw new IllegalArgumentException(quoted(String.valueOf(value)) + " is no whole number");
        }
    }

    /** {@code value} read by {@code parse}: none for no text, and a text it reads as none is no {@code what}. */
    private static <T> T iso(Object value, Function<String, T> parse, String what) {
        var text = CoerceUtils.asString(value);
        if (text == null || text.isEmpty()) {
            return null;
        }
        var read = parse.apply(text);
        if (read == null) {
            throw new IllegalArgumentException(quoted(text) + " is no " + what);
        }
        return read;
    }

    /**
     * A constant of the enum, by its name ({@link Enum#name()}, what the view contract sends). An absent value,
     * {@code null} and {@code ""} read as {@code null}: none, as an "every one" choice sends; a name the enum does not
     * have does not decode.
     */
    public static <E extends Enum<E>> FormParam<E> asEnum(String name, Class<E> type) {
        return of(name, value -> {
            var text = CoerceUtils.asString(value);
            if (text == null || text.isEmpty()) {
                return null;
            }
            for (var constant : type.getEnumConstants()) {
                if (constant.name().equals(text)) {
                    return constant;
                }
            }
            throw new IllegalArgumentException(quoted(text) + " is no " + type.getSimpleName());
        });
    }

    /** The most terms a list's order takes from a client. */
    public static final int MAX_SORT_TERMS = 16;

    /**
     * A list's order, as the view contract sends it: its terms by their fields' names, comma-separated
     * ({@code BALANCE:desc,NAME}; {@link SortTerm#wire()}), each with the spaces around it left out. An absent value,
     * {@code null} and {@code ""} read as no terms; a field the enum does not have, another direction, or more than
     * {@link #MAX_SORT_TERMS} terms does not decode.
     */
    public static <F extends Enum<F>> FormParam<List<SortTerm<F>>> asSort(String name, Class<F> fields) {
        return new FormParam<>(name, Kind.SORT, value -> {
            var text = CoerceUtils.asString(value);
            var terms = new ArrayList<SortTerm<F>>();
            if (text == null || text.isEmpty()) {
                return List.copyOf(terms);
            }
            var parts = text.split(",", -1);
            if (parts.length > MAX_SORT_TERMS) {
                throw new IllegalArgumentException(parts.length + " terms of " + fields.getSimpleName() + ": at most "
                        + MAX_SORT_TERMS);
            }
            for (var part : parts) {
                var term = SortTerm.ofWire(Spaces.strip(part), fields.getEnumConstants());
                if (term == null) {
                    throw new IllegalArgumentException(quoted(part) + " is no term of " + fields.getSimpleName());
                }
                terms.add(term);
            }
            return List.copyOf(terms);
        });
    }

    /**
     * A text the client ciphers with the key of its connection (a password): the application deciphers it
     * ({@link CubeApplication#decipherClientValue}). One the client did not send does not decode either.
     */
    public static FormParam<String> ciphered(String name) {
        return new FormParam<>(name, Kind.CIPHERED, (app, value) -> {
            var text = CoerceUtils.asString(value);
            if (text == null) {
                throw new ClientInputException("form value '" + name + "' is ciphered and was not sent");
            }
            return app.decipherClientValue(text);
        });
    }

    /**
     * The files the user chose in one gesture, as the client tells them ({@link ChosenFile}): a list of
     * {@code {"id", "name", "size", "type"}}. The content stays with the client until a presenter reads it.
     */
    public static FormParam<List<ChosenFile>> files(String name) {
        return new FormParam<>(name, Kind.FILES, FormParam::chosenFiles);
    }

    /** One file the user chose ({@link #files}); a list with more than one does not decode. */
    public static FormParam<ChosenFile> file(String name) {
        return new FormParam<>(name, Kind.FILES, value -> {
            var files = chosenFiles(value);
            if (files.size() != 1) {
                throw new IllegalArgumentException("one file expected, " + files.size() + " sent");
            }
            return files.get(0);
        });
    }

    /** At most this many files in one gesture. */
    public static final int MAX_FILES = 100;

    private static List<ChosenFile> chosenFiles(Object value) {
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("a list of files expected");
        }
        if (list.size() > MAX_FILES) {
            throw new IllegalArgumentException(list.size() + " files, more than " + MAX_FILES);
        }
        var files = new ArrayList<ChosenFile>(list.size());
        for (var item : list) {
            if (!(item instanceof Map<?, ?> file) || !(file.get("id") instanceof String id) || id.isBlank()
                    || id.length() > 64 || !(file.get("name") instanceof String fileName) || fileName.length() > 255
                    || !(file.get("size") instanceof Number size)) {
                throw new IllegalArgumentException("a file is {id, name, size, type}");
            }
            var type = file.get("type") instanceof String t && t.length() <= 255 ? t : "";
            files.add(new ChosenFile(id, fileName, size.longValue(), type));
        }
        return List.copyOf(files);
    }

    /** A value with its own conversion. */
    public static <T> FormParam<T> of(String name, Function<Object, T> decoder) {
        return new FormParam<>(name, Kind.VALUE, decoder);
    }

    /** What a form value carries: a field holds only a value ({@link FieldProp}). */
    enum Kind {
        /** A value of the user's: a text, a number, a boolean, an enum, a day, a moment or a time. */
        VALUE,
        /** A secret the client ciphers. */
        CIPHERED,
        /** The files the user chose. */
        FILES,
        /** A list's order. */
        SORT
    }

    private final String name;

    private final Kind kind;

    private final BiFunction<CubeApplication, Object, T> decoder;

    private FormParam(String name, Kind kind, Function<Object, T> decoder) {
        this(name, kind, (app, value) -> decoder.apply(value));
    }

    private FormParam(String name, Kind kind, BiFunction<CubeApplication, Object, T> decoder) {
        this.name = name;
        this.kind = kind;
        this.decoder = decoder;
    }

    Kind kind() {
        return kind;
    }

    public String name() {
        return name;
    }

    /** Whether the client ciphers the value with the key of its connection ({@link #ciphered(String)}). */
    public boolean ciphered() {
        return kind == Kind.CIPHERED;
    }

    /**
     * The value of the field in the form data, decoded.
     *
     * @throws ClientInputException  if the value does not decode: the client sent what the action cannot take, whatever
     *             the decoder threw; a ciphered value sent before its connection agreed a key, too
     * @throws IllegalStateException  for a ciphered value read with no application, the server's failure
     * @throws UnsupportedOperationException for a ciphered value in an application with no remote client
     */
    public T read(Map<String, Object> formData, CubeApplication app) {
        if (this.ciphered() && app == null) {
            throw new IllegalStateException("form value '" + name + "' is ciphered, and no application deciphers it");
        }
        try {
            return decoder.apply(app, formData.get(name));
        } catch (ClientInputException e) {
            throw e;
        } catch (UnsupportedOperationException e) {
            // an application that takes no ciphered values was sent one: the server's mistake; any other decoder's is
            // the client's, as every other failure of a conversion
            if (this.ciphered()) {
                throw e;
            }
            throw new ClientInputException("form value '" + name + "' does not convert: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ClientInputException("form value '" + name + "' does not convert: " + e.getMessage(), e);
        }
    }
}
