package br.com.wdc.framework.domain.criteria;

/**
 * Criterion for a text field.
 *
 * <p>
 * Extends {@link ComparableCriterion} because text is ordered too — {@code name().ge("M")} is a legitimate query — and
 * adds pattern searches.
 * </p>
 *
 * <p>
 * <b>The wildcards are part of the value</b> of {@code like} and {@code ilike}: {@code like("%CAFE%")} differs from
 * {@code like("CAFE")}, exactly as in SQL, and {@link #ESCAPE} makes a wildcard literal. Adding them automatically
 * would seem convenient, but would take from whoever writes the query the ability to anchor at the start — which is
 * precisely what decides whether an index is used.
 * </p>
 *
 * @param <C> type of the {@code XxxCriteria} that holds this field
 */
public class TextCriterion<C> extends ComparableCriterion<C, String> {

    public TextCriterion(C owner, String name) {
        super(owner, name);
    }

    // Covariant return: without it, or() would return the superclass and the chain would lose like and ilike.
    @Override
    public TextCriterion<C> or() {
        super.or();
        return this;
    }

    @Override
    public TextCriterion<C> and() {
        super.and();
        return this;
    }

    /** {@code LIKE}, case-sensitive. Null or empty text adds no request. */
    public C like(String pattern) {
        return empty(pattern) ? owner() : add(Operator.LIKE, pattern);
    }

    /** {@code ILIKE}, case-insensitive. Null or empty text adds no request. */
    public C ilike(String pattern) {
        return empty(pattern) ? owner() : add(Operator.ILIKE, pattern);
    }

    /**
     * {@code LIKE} over the folded text: accents and case aside on both sides, so {@code flike("%sao%")} matches
     * {@code SÃO PAULO} and {@code São Paulo}. The wildcards are part of the value, as in {@link #like}. Null or empty
     * text adds no request.
     */
    public C flike(String pattern) {
        return empty(pattern) ? owner() : add(Operator.FLIKE, pattern);
    }

    /**
     * The text anywhere in the field, accents and case aside: {@code containingFolded("sao")} and
     * {@code containingFolded("São")} both match {@code SÃO PAULO}. The value is literal, as in {@link #containing}.
     */
    public C containingFolded(String fragment) {
        return empty(fragment) ? owner() : flike("%" + escape(fragment) + "%");
    }

    /**
     * The field starts with the text, accents and case aside: {@code startingWithFolded("sao")} matches
     * {@code São Paulo}. The value is literal, as in {@link #containing}.
     */
    public C startingWithFolded(String prefix) {
        return empty(prefix) ? owner() : flike(escape(prefix) + "%");
    }

    /**
     * Each word of the text starts some word of the field, accents and case aside: {@code matchingWords("farm sao")}
     * matches {@code Farmácia São José}. It is the search a person types into a box — the words in any order, each one
     * cut short. A word is a run of letters and digits ({@link Words}), so {@code "s.a."} asks for {@code s} and
     * {@code a}, and a text with no word in it (null, empty, only punctuation) adds no request. A word of
     * {@link Words#MAX_WORD} characters or more is no word: a text of such words alone asks, and matches nothing.
     *
     * <p>
     * Unlike {@link #containing}, it does not scan the text: PostgreSQL answers it from an index of the words
     * ({@code FoldedText.wordsIndex} of {@code framework-jooq}), which keeps it fast on large tables.
     * </p>
     */
    public C matchingWords(String text) {
        return Words.hasWord(text) ? add(Operator.WORDS, text) : owner();
    }

    /**
     * {@code ILIKE '%value%'} — the most common substring search, with the wildcards added for convenience. The value is
     * literal: a {@code %} or {@code _} in it is searched for, not taken as a wildcard.
     */
    public C containing(String fragment) {
        return empty(fragment) ? owner() : ilike("%" + escape(fragment) + "%");
    }

    /**
     * {@code ILIKE 'value%'} — anchored at the start, which is what lets the database use an index. The value is
     * literal, as in {@link #containing}.
     */
    public C startingWith(String prefix) {
        return empty(prefix) ? owner() : ilike(escape(prefix) + "%");
    }

    /** The escape character of patterns; the SQL translation declares it ({@code ESCAPE '\'}). */
    public static final char ESCAPE = '\\';

    /** The text as a literal inside a pattern: {@code %}, {@code _} and {@link #ESCAPE} itself get the escape in front. */
    public static String escape(String text) {
        var out = new StringBuilder(text.length() + 4);
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '%' || ch == '_' || ch == ESCAPE) {
                out.append(ESCAPE);
            }
            out.append(ch);
        }
        return out.toString();
    }

    private static boolean empty(String s) {
        return s == null || s.isEmpty();
    }
}
