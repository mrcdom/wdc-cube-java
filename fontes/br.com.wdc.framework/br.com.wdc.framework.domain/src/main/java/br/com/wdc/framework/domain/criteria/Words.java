package br.com.wdc.framework.domain.criteria;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The rule of folded text and of words ({@link br.com.wdc.framework.commons.lang.Words}, where a presentation reaches
 * it too), as the criteria take it: what {@link TextCriterion#flike} compares, and what
 * {@link TextCriterion#matchingWords} splits. With what the database's functions are written from: the marks
 * ({@link #MARK}) and the characters of a word ({@link #WORD_CHARACTER}) as patterns of the Java rule. Loading this
 * class installs the JVM's {@code Normalizer} ({@link NormalizerDecomposer}) as the rule's decomposer.
 */
public final class Words {

    static {
        br.com.wdc.framework.commons.lang.Words.useDecomposer(NormalizerDecomposer.INSTANCE);
    }

    /** {@link br.com.wdc.framework.commons.lang.Words#FOLDS}. */
    public static final Map<String, String> FOLDS = br.com.wdc.framework.commons.lang.Words.FOLDS;

    /** A combining mark ({@code \p{M}}): what {@link #fold} removes after the canonical decomposition (NFD). */
    public static final Pattern MARK = Pattern.compile("\\p{M}");

    /** A character of a word ({@code [\p{L}\p{N}]}): a letter or a digit. Anything else separates words. */
    public static final Pattern WORD_CHARACTER = Pattern.compile("[\\p{L}\\p{N}]");

    private Words() {
        // NOOP
    }

    /** {@link br.com.wdc.framework.commons.lang.Words#fold}. */
    public static String fold(String text) {
        return br.com.wdc.framework.commons.lang.Words.fold(text);
    }

    /** {@link br.com.wdc.framework.commons.lang.Words#MAX_WORD}. */
    public static final int MAX_WORD = br.com.wdc.framework.commons.lang.Words.MAX_WORD;

    /** {@link br.com.wdc.framework.commons.lang.Words#hasWord}. */
    public static boolean hasWord(String text) {
        return br.com.wdc.framework.commons.lang.Words.hasWord(text);
    }

    /** {@link br.com.wdc.framework.commons.lang.Words#split}. */
    public static List<String> split(String text) {
        return br.com.wdc.framework.commons.lang.Words.split(text);
    }

    /** {@link br.com.wdc.framework.commons.lang.Words#matches}. */
    public static boolean matches(String text, List<String> asked) {
        return br.com.wdc.framework.commons.lang.Words.matches(text, asked);
    }

    /** {@link br.com.wdc.framework.commons.lang.Words#matchesText}. */
    public static Boolean matchesText(String text, String query) {
        return br.com.wdc.framework.commons.lang.Words.matchesText(text, query);
    }
}
