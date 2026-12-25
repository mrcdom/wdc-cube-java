package br.com.wdc.framework.cube;

import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

import br.com.wdc.framework.commons.lang.CoerceUtils;

/**
 * One value an event reads from the form data a remote client sends with it: the name it goes by and how it decodes.
 * The scope declares it with the event ({@link Scope#eventOf(int, FormParam)}).
 */
public final class FormParam<T> {

    public static FormParam<Long> asLong(String name) {
        return of(name, CoerceUtils::asLong);
    }

    public static FormParam<Integer> asInt(String name) {
        return of(name, CoerceUtils::asInteger);
    }

    public static FormParam<String> asString(String name) {
        return of(name, CoerceUtils::asString);
    }

    /**
     * A text the client ciphers with the key of its connection (a password): the application deciphers it
     * ({@link CubeApplication#decipherClientValue}). One the client did not send does not decode either.
     */
    public static FormParam<String> ciphered(String name) {
        return new FormParam<>(name, true, (app, value) -> {
            var text = CoerceUtils.asString(value);
            if (text == null) {
                throw new ClientInputException("form value '" + name + "' is ciphered and was not sent");
            }
            return app.decipherClientValue(text);
        });
    }

    /** A value with its own conversion. */
    public static <T> FormParam<T> of(String name, Function<Object, T> decoder) {
        return new FormParam<>(name, false, (app, value) -> decoder.apply(value));
    }

    private final String name;

    private final boolean ciphered;

    private final BiFunction<CubeApplication, Object, T> decoder;

    private FormParam(String name, boolean ciphered, BiFunction<CubeApplication, Object, T> decoder) {
        this.name = name;
        this.ciphered = ciphered;
        this.decoder = decoder;
    }

    public String name() {
        return name;
    }

    /** Whether the client ciphers the value with the key of its connection ({@link #ciphered(String)}). */
    public boolean ciphered() {
        return ciphered;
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
        if (ciphered && app == null) {
            throw new IllegalStateException("form value '" + name + "' is ciphered, and no application deciphers it");
        }
        try {
            return decoder.apply(app, formData.get(name));
        } catch (ClientInputException e) {
            throw e;
        } catch (UnsupportedOperationException e) {
            // an application that takes no ciphered values was sent one: the server's mistake; any other decoder's is
            // the client's, as every other failure of a conversion
            if (ciphered) {
                throw e;
            }
            throw new ClientInputException("form value '" + name + "' does not convert: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ClientInputException("form value '" + name + "' does not convert: " + e.getMessage(), e);
        }
    }
}
