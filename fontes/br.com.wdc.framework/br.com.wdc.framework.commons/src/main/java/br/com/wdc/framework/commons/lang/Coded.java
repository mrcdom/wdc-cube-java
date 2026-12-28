package br.com.wdc.framework.commons.lang;

/**
 * How an enum's constant is written where a person types and keeps it: the address ({@code ?pt-tab=medicalNotes}),
 * the browser's store. A request, an event and a scope carry its {@link Enum#name() name}; there it goes by its code.
 *
 * <p>
 * A constant's code is its name in lower camel case ({@code MEDICAL_NOTES} → {@code medicalNotes}, {@code PETS} →
 * {@code pets}). An enum whose codes must be others, kept from an older address or shorter than the name, implements
 * {@code Coded} and gives each constant its own ({@code DAYS7("7d")}); a code is the constant's alone, never blank.
 * </p>
 *
 * <p>
 * What an address says is the user's: a code no constant has reads as none ({@link #of}), and the place's default
 * applies.
 * </p>
 */
public interface Coded {

    /** The constant's code, as the address and the store hold it. */
    String code();

    /** {@code value}'s code: its own when it is {@code Coded}, else its name in lower camel case. */
    static String codeOf(Enum<?> value) {
        return value instanceof Coded coded ? coded.code() : lowerCamel(value.name());
    }

    /** The constant of {@code constants} whose {@link #codeOf code} is {@code code}; {@code null} for none. */
    static <E extends Enum<E>> E of(E[] constants, String code) {
        if (code == null) {
            return null;
        }
        var trimmed = Spaces.strip(code);
        for (var constant : constants) {
            if (codeOf(constant).equals(trimmed)) {
                return constant;
            }
        }
        return null;
    }

    /** {@code PET_COUNT} → {@code petCount}, {@code DAYS7} → {@code days7}; a name not in capitals stays as it is. */
    static String lowerCamel(String name) {
        if (!name.equals(name.toUpperCase(java.util.Locale.ROOT))) {
            return name;
        }
        var out = new StringBuilder();
        for (var part : name.toLowerCase(java.util.Locale.ROOT)
                .split("_+")) {
            if (part.isEmpty()) {
                continue;
            }
            out.append(out.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
        }
        return out.toString();
    }
}
