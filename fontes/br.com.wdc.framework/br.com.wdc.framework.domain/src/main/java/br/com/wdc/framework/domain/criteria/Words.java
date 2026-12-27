package br.com.wdc.framework.domain.criteria;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The rule of folded text and of words, the same in every backend: what {@link TextCriterion#flike} compares, and what
 * {@link TextCriterion#matchingWords} splits.
 *
 * <p>
 * <b>A folded text has no accents and is in lower case</b>: {@code Farmácia São} is {@code farmacia sao},
 * {@code Straße} is {@code strasse}. <b>A word is a longest run of letters and digits, once folded.</b> A text matches
 * the words asked for when <b>each</b> of them is the start of <b>some</b> word of the field: {@code farm sao} matches
 * {@code Farmácia São José}; {@code s.a.} asks for {@code s} and {@code a}; {@code São-José} has the words {@code sao}
 * and {@code jose}.
 * </p>
 *
 * <p>
 * The rule is the library's, not the database's: left to themselves the engines fold and split differently, and the
 * same criteria would answer differently in each. The database answers through the functions of {@code FoldedText}
 * ({@code framework-jooq}), written from this same rule; on H2 they are this class itself.
 * </p>
 */
public final class Words {

    /**
     * Letters that lose no mark under canonical decomposition but that accent removal folds: {@code ß} is {@code ss},
     * {@code ø} is {@code o}.
     */
    public static final Map<String, String> FOLDS = folds(
            "ß", "ss",
            "ẞ", "ss",
            "æ", "ae",
            "Æ", "ae",
            "œ", "oe",
            "Œ", "oe",
            "ø", "o",
            "Ø", "o",
            "đ", "d",
            "Đ", "d",
            "ð", "d",
            "Ð", "d",
            "ł", "l",
            "Ł", "l",
            "þ", "th",
            "Þ", "th",
            "ı", "i");

    /** A combining mark ({@code \p{M}}): what {@link #fold} removes after the canonical decomposition (NFD). */
    public static final Pattern MARK = Pattern.compile("\\p{M}");

    /** A character of a word ({@code [\p{L}\p{N}]}): a letter or a digit. Anything else separates words. */
    public static final Pattern WORD_CHARACTER = Pattern.compile("[\\p{L}\\p{N}]");

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private Words() {
        // NOOP
    }

    /** The pairs letter → folded, in their order: the SQL written from them is the same text on every run. */
    private static Map<String, String> folds(String... pairs) {
        var map = new LinkedHashMap<String, String>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * The text without accents and in lower case: {@code Farmácia São} → {@code farmacia sao}, {@code Straße} →
     * {@code strasse}. {@code null} for {@code null}: as the SQL function, which is {@code STRICT}.
     */
    public static String fold(String text) {
        if (text == null) {
            return null;
        }
        var unmarked = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                .replaceAll("");
        var out = new StringBuilder(unmarked.length());
        unmarked.codePoints()
                .forEach(cp -> {
                    var ch = Character.toString(cp);
                    out.append(FOLDS.getOrDefault(ch, ch));
                });
        return out.toString()
                .toLowerCase(Locale.ROOT);
    }

    /**
     * The words of the text, folded, in order, repeats kept: {@code Farmácia São-José 12A} → {@code farmacia},
     * {@code sao}, {@code jose}, {@code 12a}. None for {@code null}.
     */
    public static List<String> split(String text) {
        if (text == null) {
            return List.of();
        }
        var words = new ArrayList<String>();
        for (var word : NOT_A_WORD.split(fold(text))) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return List.copyOf(words);
    }

    /**
     * {@code true} when the text matches the words asked for: each of them starts some word of the text. No word asked
     * for matches nothing — the criterion never asks with none.
     */
    public static boolean matches(String text, List<String> asked) {
        if (asked.isEmpty()) {
            return false;
        }
        var own = split(text);
        return asked.stream()
                .allMatch(word -> own.stream()
                        .anyMatch(candidate -> candidate.startsWith(word)));
    }

    /**
     * {@link #matches(String, List)} with the words of {@code query}: the function {@code wdc_words_match} of H2, which
     * has no text search of its own. {@code null} for a {@code null} text or query, as a {@code STRICT} function.
     */
    public static Boolean matchesText(String text, String query) {
        if (text == null || query == null) {
            return null;
        }
        return matches(text, split(query));
    }
}
