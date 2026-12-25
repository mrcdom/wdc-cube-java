package br.com.wdc.framework.codegen;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The CLDR cardinal plural rules ({@code plurals.json}, CLDR 48) of the languages the generated message code knows,
 * written into it for the catalog's languages: the runtimes have no CLDR of their own (Java 8 under Codename One,
 * TeaVM), except TypeScript, which asks {@code Intl.PluralRules} and gets the same categories.
 *
 * <p>
 * A rule is a condition over the operands of a plain decimal, in a syntax Java and Dart share: {@code i} the integer
 * digits ({@code long}/{@code int}), {@code v} the number of fraction digits, without trailing zeros ({@code int}),
 * {@code n} the absolute value ({@code double}). The exponent of the compact forms is always 0, so the rules that need
 * it are written without it. The first rule that holds gives the category; none, {@code other}.
 * </p>
 *
 * <p>
 * A language is looked up by its tag, then by its language alone ({@code pt-PT}, then {@code pt}). A language not here
 * is added with its rules from CLDR.
 * </p>
 */
public final class PluralRules {

    /** A category and the condition that gives it. */
    public record Rule(String category, String condition) {
    }

    private static final String MILLIONS = "i != 0 && i % 1000000 == 0 && v == 0";

    private static final Map<String, List<Rule>> RULES = new LinkedHashMap<>();

    static {
        RULES.put("en", List.of(new Rule("one", "i == 1 && v == 0")));
        RULES.put("de", List.of(new Rule("one", "i == 1 && v == 0")));
        RULES.put("it", List.of(new Rule("one", "i == 1 && v == 0"), new Rule("many", MILLIONS)));
        RULES.put("es", List.of(new Rule("one", "n == 1"), new Rule("many", MILLIONS)));
        RULES.put("fr", List.of(new Rule("one", "i == 0 || i == 1"), new Rule("many", MILLIONS)));
        RULES.put("pt", List.of(new Rule("one", "i == 0 || i == 1"), new Rule("many", MILLIONS)));
        RULES.put("pt-pt", List.of(new Rule("one", "i == 1 && v == 0"), new Rule("many", MILLIONS)));
    }

    private PluralRules() {
    }

    /** The rules of the language of {@code tag}, in order; refused, naming it, for a language not known. */
    public static List<Rule> of(String tag) {
        var normalized = tag.replace('_', '-')
                .toLowerCase(Locale.ROOT);
        var rules = RULES.get(normalized);
        if (rules == null) {
            var dash = normalized.indexOf('-');
            rules = RULES.get(dash < 0 ? normalized : normalized.substring(0, dash));
        }
        if (rules == null) {
            throw new IllegalStateException("No plural rules for the language " + tag + ": add its CLDR rules to "
                    + PluralRules.class.getName());
        }
        return rules;
    }

    /** Whether the language of {@code tag} is known. */
    public static boolean knows(String tag) {
        try {
            of(tag);
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }
}
