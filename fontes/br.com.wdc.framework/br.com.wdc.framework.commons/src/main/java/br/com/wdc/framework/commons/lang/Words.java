package br.com.wdc.framework.commons.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The rule of folded text and of words: one rule for the database, the actions and the presentations. What a
 * criterion's {@code flike} compares and its {@code matchingWords} splits, and what a presenter searches a list it
 * holds with. It runs wherever the framework runs, the browser's presentations included.
 * <p>
 * <b>A folded text has no accents and is in lower case</b>: {@code Farmácia São} is {@code farmacia sao},
 * {@code Straße} is {@code strasse}. <b>A word is a longest run of letters and digits, once folded.</b> A text matches
 * the words asked for when <b>each</b> of them is the start of <b>some</b> word of the field: {@code farm sao} matches
 * {@code Farmácia São José}; {@code s.a.} asks for {@code s} and {@code a}; {@code São-José} has the words {@code sao}
 * and {@code jose}.
 * <p>
 * The rule is the library's, not the database's: left to themselves the engines fold and split differently, and the
 * same criteria would answer differently in each. The database answers through the functions of {@code FoldedText}
 * ({@code framework-jooq}), written from this same rule; on H2 they are this class itself.
 * <p>
 * The marks come off through a {@link Decomposer}: the canonical decomposition (NFD) of each letter, its combining
 * marks removed. By default, {@link #TABLE}, a table made from the JVM's {@code java.text.Normalizer}, which a
 * runtime without one (TeaVM) does not have. A JVM host installs the Normalizer's itself at start
 * ({@code useDecomposer(NormalizerDecomposer.INSTANCE)}, of {@code framework-domain}); the two give the same text for
 * every code point, which the commons' tests prove.
 */
public final class Words {

    /** What takes the marks off a text: its canonical decomposition (NFD), the combining marks removed. */
    @FunctionalInterface
    public interface Decomposer {

        String unmark(String text);
    }

    /**
     * A word of this many characters or more is no word: {@link #split} leaves it out, and so do the database's
     * functions, so a long run of letters (a pasted token, a hash) neither fills the index nor is searched for. A
     * query of such words alone asks for words, and matches nothing.
     */
    public static final int MAX_WORD = 512;

    /** The decomposer of a runtime without {@code java.text.Normalizer}: a table made from it, and Hangul's rule. */
    public static final Decomposer TABLE = FoldTable::unmark;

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

    private static final AtomicReference<Decomposer> DECOMPOSER = new AtomicReference<>(TABLE);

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

    /** Makes {@code decomposer} the one {@link #fold} takes the marks off with (a JVM host's, at start). */
    public static void useDecomposer(Decomposer decomposer) {
        DECOMPOSER.set(Objects.requireNonNull(decomposer, "decomposer"));
    }

    /** The decomposer {@link #fold} takes the marks off with. */
    public static Decomposer decomposer() {
        return DECOMPOSER.get();
    }

    /**
     * The text without accents and in lower case: {@code Farmácia São} → {@code farmacia sao}, {@code Straße} →
     * {@code strasse}. {@code null} for {@code null}: as the SQL function, which is {@code STRICT}.
     */
    public static String fold(String text) {
        if (text == null) {
            return null;
        }
        var unmarked = DECOMPOSER.get()
                .unmark(text);
        var out = new StringBuilder(unmarked.length());
        for (int i = 0; i < unmarked.length();) {
            var cp = unmarked.codePointAt(i);
            var ch = unmarked.substring(i, i + Character.charCount(cp));
            var folded = FOLDS.get(ch);
            out.append(folded != null ? folded : ch);
            i += Character.charCount(cp);
        }
        return out.toString()
                .toLowerCase(Locale.ROOT);
    }

    /**
     * Whether the code point is a character of a word: a letter ({@code \p{L}}) or a digit ({@code \p{N}}). Anything
     * else separates words.
     */
    public static boolean isWordCharacter(int codePoint) {
        if (Character.isLetter(codePoint)) {
            return true;
        }
        var type = Character.getType(codePoint);
        return type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER
                || type == Character.OTHER_NUMBER;
    }

    /**
     * The words of the text, folded, in order, repeats kept: {@code Farmácia São-José 12A} → {@code farmacia},
     * {@code sao}, {@code jose}, {@code 12a}; a run of {@link #MAX_WORD} characters or more is left out. None for
     * {@code null}.
     */
    public static List<String> split(String text) {
        if (text == null) {
            return List.of();
        }
        var folded = fold(text);
        var words = new ArrayList<String>();
        var word = new StringBuilder();
        for (int i = 0; i < folded.length();) {
            var cp = folded.codePointAt(i);
            if (isWordCharacter(cp)) {
                word.appendCodePoint(cp);
            } else if (word.length() > 0) {
                addWord(words, word);
                word.setLength(0);
            }
            i += Character.charCount(cp);
        }
        if (word.length() > 0) {
            addWord(words, word);
        }
        return List.copyOf(words);
    }

    private static void addWord(List<String> words, StringBuilder word) {
        if (word.codePointCount(0, word.length()) < MAX_WORD) {
            words.add(word.toString());
        }
    }

    /**
     * {@code true} when the text has a run of letters or digits, of any length: what a search box asks for, even when
     * its words are all too long to be words ({@link #MAX_WORD}). A text with none (null, empty, only punctuation)
     * asks for nothing.
     */
    public static boolean hasWord(String text) {
        if (text == null) {
            return false;
        }
        var folded = fold(text);
        for (int i = 0; i < folded.length();) {
            var cp = folded.codePointAt(i);
            if (isWordCharacter(cp)) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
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
        for (var word : asked) {
            var found = false;
            for (var candidate : own) {
                if (candidate.startsWith(word)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@link #matches(String, List)} with the words of {@code query}: a presentation's search over a list it holds,
     * and the function {@code wdc_words_match} of H2, which has no text search of its own. {@code null} for a
     * {@code null} text or query, as a {@code STRICT} function.
     */
    public static Boolean matchesText(String text, String query) {
        if (text == null || query == null) {
            return null;
        }
        return matches(text, split(query));
    }
}
