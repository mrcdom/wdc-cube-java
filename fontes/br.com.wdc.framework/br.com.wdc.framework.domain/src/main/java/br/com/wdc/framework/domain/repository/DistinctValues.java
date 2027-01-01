package br.com.wdc.framework.domain.repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import br.com.wdc.framework.domain.criteria.Words;
import br.com.wdc.framework.domain.exception.InvalidRequestException;

/**
 * The values of a field under a criteria, with how many rows hold each: what a filter panel offers for a field, and
 * what an autocomplete suggests ({@link DistinctValuesRepository}).
 *
 * @param values the values, in the order of the {@link Options}
 * @param more   {@code true} when the rows hold more values than came back: the list is not the whole domain. Never cut
 *               in silence.
 */
public record DistinctValues(List<Value> values, boolean more) {

    public DistinctValues {
        values = List.copyOf(values);
    }

    /**
     * A value of the field, and how many rows hold it.
     *
     * @param value the value; {@code null} is the blank: the rows with no value
     * @param count how many rows hold it
     * @param label the value's label, when {@link Options#label} names the field that holds it: {@code null} for the
     *              rows with a value and no label, for the blank, and when no label was asked for
     */
    public record Value(Object value, long count, String label) {
    }

    /**
     * How the values are read.
     *
     * @param limit how many values come back, 1 to {@link #MAX_LIMIT}: more than a page of rows, so that a whole domain
     *              (the cities of a country) comes in one call. More are not an error: {@link DistinctValues#more}.
     * @param text  only the values whose text has this one, accents and case aside: the exact one first, then those that
     *              start with it, then those that have it elsewhere. For an autocomplete. A text field only; a text with
     *              nothing but spaces finds nothing. {@code null}: every value.
     * @param blank whether the blank comes, first, when some row has no value: the "(Blank)" of a filter. Never with a
     *              text.
     * @param label another text field of the bean that labels each value: a code and its name ({@code 3550308},
     *              {@code São Paulo - SP}). The values then come in the order of their labels, and a text is looked for
     *              in the label. A value with two labels comes once for each; one with none comes after the labelled
     *              ones. {@code null}: none.
     */
    public record Options(int limit, String text, boolean blank, String label) {

        /** The first {@code limit} values, the blank among them, with no text and no label. */
        public static Options limit(int limit) {
            return new Options(limit, null, true, null);
        }

        /** Only the values that have the text; the blank does not come. */
        public Options withText(String text) {
            return new Options(limit, text, false, label);
        }

        public Options withBlank(boolean blank) {
            return new Options(limit, text, blank, label);
        }

        public Options withLabel(String label) {
            return new Options(limit, text, blank, label);
        }
    }

    // :: The rule every backend reads the values by

    /**
     * The candidates a backend reads before it orders them: an engine reads values in an order of its own (the bytes, a
     * collation), and the exact one or the shortest may lie beyond the first ones. Up to this many values matching a
     * text, every backend gives the same answer; past it, each one picks its candidates in its own order, so two
     * backends may answer different values.
     */
    public static final int CANDIDATES = 300;

    /**
     * The most values a call returns: above the cap of a page of rows ({@code RowCap.MAX_ROWS}), because a value is
     * small and a filter of a list may offer a whole domain at once.
     */
    public static final int MAX_LIMIT = 10_000;

    /**
     * The options, checked: the limit, and the text folded ({@code ""} when it has nothing but spaces: no value
     * matches).
     *
     * @throws InvalidRequestException if the limit is out of range, the label is empty, or the blank is asked for with a
     *         text
     */
    public static Options check(Options options) {
        Objects.requireNonNull(options, "options");
        if (options.label() != null && options.label()
                .isEmpty()) {
            throw new InvalidRequestException("distinct values take the name of a label field, not an empty one");
        }
        if (options.limit() < 1 || options.limit() > MAX_LIMIT) {
            throw new InvalidRequestException(
                    "distinct values take a limit of 1 to " + MAX_LIMIT + ", not " + options.limit());
        }
        if (options.text() == null) {
            return options;
        }
        if (options.blank()) {
            throw new InvalidRequestException("distinct values with a text take no blank");
        }
        return new Options(options.limit(), Words.fold(options.text()
                .trim()), false, options.label());
    }

    /** How many candidates to read for a limit: {@link #CANDIDATES}, or one more than the limit if that is more. */
    public static int candidates(int limit) {
        return Math.max(CANDIDATES, limit + 1);
    }

    /**
     * The answer from the candidates a backend read: in the order of the rule, cut to the limit.
     *
     * <p>
     * Without a text, the blank first and then the values, by their folded text (numbers by value). With a text, the
     * values that have it (folded), the exact one first, then those that start with it, then the rest, each group by
     * its folded text. With a label, by the label first, and a text is looked for in it.
     * </p>
     *
     * @param checked  the options as {@link #check} gave them
     * @param more     whether the backend left values out of the candidates
     * @param labelled whether the candidates carry labels
     */
    public static DistinctValues answer(List<Value> candidates, Options checked, boolean more, boolean labelled) {
        if ("".equals(checked.text())) {
            return new DistinctValues(List.of(), false);
        }
        Comparator<Value> compare = (a, b) -> {
            if (labelled && !Objects.equals(a.label(), b.label())) {
                if (a.label() == null) {
                    return 1;
                }
                if (b.label() == null) {
                    return -1;
                }
                var byLabel = compareValues(a.label(), b.label());
                if (byLabel != 0) {
                    return byLabel;
                }
            }
            return compareValues(a.value(), b.value());
        };
        List<Value> values;
        if (checked.text() == null) {
            values = new ArrayList<>(candidates);
            values.sort((a, b) -> a.value() == null ? (b.value() == null ? 0 : -1)
                    : b.value() == null ? 1 : compare.compare(a, b));
        } else {
            var asked = checked.text();
            record Ranked(Value value, int rank) {
            }
            values = candidates.stream()
                    .filter(v -> v.value() != null && (!labelled || v.label() != null))
                    .map(v -> new Ranked(v, rankOf(Words.fold(String.valueOf(labelled ? v.label() : v.value())),
                            asked)))
                    .filter(r -> r.rank() < 3)
                    .sorted(Comparator.comparingInt(Ranked::rank)
                            .thenComparing(Ranked::value, compare))
                    .map(Ranked::value)
                    .toList();
        }
        var cut = values.size() > checked.limit() ? values.subList(0, checked.limit()) : values;
        return new DistinctValues(cut, more || values.size() > checked.limit());
    }

    /** 0 the text itself, 1 starts with it, 2 has it, 3 does not have it; both folded. */
    private static int rankOf(String folded, String asked) {
        if (folded.equals(asked)) {
            return 0;
        }
        var at = folded.indexOf(asked);
        return at == 0 ? 1 : at > 0 ? 2 : 3;
    }

    private static int compareValues(Object a, Object b) {
        if (a instanceof Number na && b instanceof Number nb) {
            return new BigDecimal(na.toString()).compareTo(new BigDecimal(nb.toString()));
        }
        var ra = String.valueOf(a);
        var rb = String.valueOf(b);
        var byFolded = Words.fold(ra)
                .compareTo(Words.fold(rb));
        return byFolded != 0 ? byFolded : ra.compareTo(rb);
    }
}
