package br.com.wdc.framework.commons.lang;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A term of a list's order: a field the list offers to order by, ascending or descending. A list orders by its terms
 * in turn, and what they leave tied by the key, ascending.
 *
 * <p>
 * Each layer has its enum of the fields: the criteria's (server-side), the action's contract's, which travels, and a
 * view reads in its generated state. {@link #as} goes from one to the other by the constants' names, so the two
 * enums keep the same names and nothing between them is a {@code switch}.
 * </p>
 *
 * <p>
 * It travels as {@code NAME} or {@code NAME:desc} in a request and an event ({@link #wire()}), as
 * {@code {"field": "NAME", "descending": true}} in a scope, and by its field's {@link Coded code} in an address.
 * </p>
 *
 * @param <F> the enum of the fields
 * @param field the field, never {@code null}
 * @param descending from the largest, the latest, Z to A
 */
public record SortTerm<F extends Enum<F>>(F field, boolean descending) {

    public SortTerm {
        Objects.requireNonNull(field, "field");
    }

    /** By {@code field}, ascending. */
    public static <F extends Enum<F>> SortTerm<F> asc(F field) {
        return new SortTerm<>(field, false);
    }

    /** By {@code field}, descending. */
    public static <F extends Enum<F>> SortTerm<F> desc(F field) {
        return new SortTerm<>(field, true);
    }

    /** As a request and an event carry it: {@code NAME} ascending, {@code NAME:desc} descending. */
    public String wire() {
        return descending ? field.name() + ":desc" : field.name();
    }

    /**
     * The term {@code text} says ({@link #wire()}'s form, the direction {@code asc} when absent), its field one of
     * {@code fields} by name; {@code null} when it says none of them, or has a space around it (the API publishes the
     * pattern; an event strips its terms first).
     */
    public static <F extends Enum<F>> SortTerm<F> ofWire(String text, F[] fields) {
        return text == null || !text.equals(Spaces.strip(text)) ? null : parse(text, fields, false);
    }

    /** As {@link #ofWire}, the field by its {@link Coded#codeOf code}, as an address writes it. */
    public static <F extends Enum<F>> SortTerm<F> ofCode(String text, F[] fields) {
        return parse(text, fields, true);
    }

    /** As an address writes it: the field's {@link Coded#codeOf code}, and {@code :desc} when descending. */
    public String code() {
        return descending ? Coded.codeOf(field) + ":desc" : Coded.codeOf(field);
    }

    /**
     * The same terms over another enum whose constants have the same names: the contract's fields to the criteria's.
     * A name {@code target} does not have is the application's mistake.
     *
     * @throws IllegalStateException when {@code target} has no constant of a term's field's name
     */
    public static <F extends Enum<F>> List<SortTerm<F>> as(List<? extends SortTerm<?>> terms, Class<F> target) {
        var out = new ArrayList<SortTerm<F>>();
        if (terms == null) {
            return out;
        }
        for (var term : terms) {
            F field;
            try {
                field = Enum.valueOf(target, term.field()
                        .name());
            } catch (IllegalArgumentException missing) {
                throw new IllegalStateException(target.getName() + " has no " + term.field()
                        .name() + ", which " + term.field()
                                .getDeclaringClass()
                                .getName() + " has: the two enums of a list's fields keep the same names", missing);
            }
            out.add(new SortTerm<>(field, term.descending()));
        }
        return List.copyOf(out);
    }

    private static <F extends Enum<F>> SortTerm<F> parse(String text, F[] fields, boolean byCode) {
        if (text == null) {
            return null;
        }
        var trimmed = Spaces.strip(text);
        var colon = trimmed.indexOf(':');
        var name = colon < 0 ? trimmed : trimmed.substring(0, colon);
        var direction = colon < 0 ? "asc" : trimmed.substring(colon + 1);
        if (!direction.equals("asc") && !direction.equals("desc")) {
            return null;
        }
        for (var field : fields) {
            if ((byCode ? Coded.codeOf(field) : field.name()).equals(name)) {
                return new SortTerm<>(field, direction.equals("desc"));
            }
        }
        return null;
    }
}
