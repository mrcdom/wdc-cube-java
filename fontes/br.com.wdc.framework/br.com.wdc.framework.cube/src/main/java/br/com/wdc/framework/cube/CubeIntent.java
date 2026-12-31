package br.com.wdc.framework.cube;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.commons.lang.Coded;
import br.com.wdc.framework.commons.lang.CoerceUtils;
import br.com.wdc.framework.commons.lang.IsoText;
import br.com.wdc.framework.commons.lang.SortTerm;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.util.QueryStringBuilder;
import br.com.wdc.framework.cube.util.QueryStringParser;

/**
 * This class represents a composition between WebFlowPath and a bunch of parameters. It is through this class that
 * application commands the browsing from one application presentation state to another.
 */
public class CubeIntent {

    private static final Log LOG = Log.getLogger(CubeIntent.class);

    public static CubeIntent parse(String placeStr) {
        // If we have a not blank URI, then we will proceed with URI parsing
        var intent = new CubeIntent();
        if (StringUtils.isNotBlank(placeStr)) {
            // the place's name, and what follows the first '?': a '?' in a value belongs to it
            String[] parts = placeStr.split("\\?", 2);
            intent.setPlace(CubePlace.unresolved(parts[0]));
            if (parts.length > 1) {
                QueryStringParser.parse(intent, parts[1]);
            }
        } else {
            intent.setPlace(CubePlace.unresolved("unknown"));
        }
        return intent;
    }

    // :: Instance

    private CubePlace place;

    /** A parameters collection */
    private Map<String, Object> parameters;

    /** A attributes collection */
    private Map<String, Object> attributes;

    /**
     * Default constructor.
     *
     * @param path A mandatory path
     */
    public CubeIntent() {
        this.parameters = new LinkedHashMap<>();
    }

    public CubePlace getPlace() {
        return this.place;
    }

    public void setPlace(CubePlace place) {
        this.place = place;
    }

    /** Another intent with the same place, parameters and attributes, which can change apart from this one. */
    CubeIntent copy() {
        var copy = new CubeIntent();
        copy.place = this.place;
        copy.parameters.putAll(this.parameters);
        if (this.attributes != null) {
            copy.attributes = new HashMap<>(this.attributes);
        }
        return copy;
    }

    public void setAttribute(String name, Object value) {
        if (this.attributes == null) {
            this.attributes = new HashMap<>();
        }
        this.attributes.put(name, value);
    }

    public Object getAttribute(String name) {
        if (this.attributes == null) {
            return null;
        } else {
            return this.attributes.get(name);
        }
    }

    public Object removeAttribute(String name) {
        if (this.attributes == null) {
            return null;
        } else {
            return this.attributes.remove(name);
        }
    }

    /** Offers {@code slot} under {@code name}; {@code null} takes the one offered away. */
    public void setScopeSlot(String name, ScopeSlot slot) {
        if (slot == null) {
            this.removeAttribute(name);
        } else {
            this.setAttribute(name, slot);
        }
    }

    /**
     * Shows {@code scope}, of the presenter of {@code place}, in the slot offered under {@code slotName}. A slot never
     * comes from the address: the parent offers it in the same navigation, so a missing one is a mistake in the parent
     * of {@code place}, and this fails naming it. The intent's own place is the navigation's target, which is the
     * place that asks only when it is the deepest.
     *
     * @throws IllegalStateException when no slot was offered under {@code slotName}
     */
    public void showScope(String slotName, Scope scope, CubePlace place) {
        var slot = this.getScopeSlot(slotName);
        if (slot == null) {
            var name = place != null ? place.getName() : "?";
            throw new IllegalStateException(name + ": no slot was offered by its parent");
        }
        slot.setScope(scope);
    }

    public ScopeSlot getScopeSlot(String name) {
        var value = this.getAttribute(name);
        if (value instanceof ScopeSlot v) {
            return v;
        }
        return null;
    }

    /**
     * Remove all parameters of this URL.
     */
    public void clearParameters() {
        this.parameters.clear();
    }

    /**
     * Remove a specific parameter.
     *
     * @param name The parameter's name
     */
    public Object removeParameter(final String name) {
        return this.parameters.remove(name);
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a String specifying the value of the parameter
     */
    public void setParameter(final String name, final String value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a BigDecimal specifying the value of the parameter
     */
    public final void setParameter(final String name, final BigDecimal value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Double specifying the value of the parameter
     */
    public final void setParameter(final String name, final Double value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Float specifying the value of the parameter
     */
    public final void setParameter(final String name, final Float value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a BigInteger specifying the value of the parameter
     */
    public final void setParameter(final String name, final BigInteger value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Long specifying the value of the parameter
     */
    public final void setParameter(final String name, final Long value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Short specifying the value of the parameter
     */
    public final void setParameter(final String name, final Short value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Integer specifying the value of the parameter
     */
    public final void setParameter(final String name, final Integer value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Byte specifying the value of the parameter
     */
    public final void setParameter(final String name, final Byte value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter single value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name  a String specifying the name of the parameter
     * @param value a Character specifying the value of the parameter
     */
    public final void setParameter(final String name, final Character value) {
        if (value == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, value);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a String array specifying the multiple value of the parameter
     */
    public final void setParameter(final String name, final String[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a BigDecimal array specifying the multiple value of the parameter
     */
    public final void setParameter(final String name, final BigDecimal[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Double array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Double[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Float array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Float[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a BigInteger array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final BigInteger[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Long array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Long[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Integer array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Integer[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Short array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Short[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Byte array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Byte[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * Sets or replace a parameter multiple value. Parameters will became part of the hash token in the history. Be
     * careful and choose short form for names and values.
     *
     * @param name   a String specifying the name of the parameter
     * @param values a Character array specifying the multiple value of the parameter
     */
    public void setParameter(final String name, final Character[] values) {
        if (values == null) {
            this.parameters.remove(name);
        } else {
            this.parameters.put(name, values);
        }
    }

    /**
     * <p>
     * Returns the value of a request parameter, or null if the parameter does not exist.
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name a String specifying the name of the parameter
     * @return a Object representing the value of the parameter
     */
    public final Object getParameterValue(final String name) {
        return this.parameters.get(name);
    }

    /** The value of {@code name}; of a name given more than once, its first value. */
    private Object singleValue(final String name) {
        var value = this.parameters.get(name);
        if (value instanceof Object[] values) {
            return values.length > 0 ? values[0] : null;
        }
        if (value instanceof Iterable<?> values) {
            var it = values.iterator();
            return it.hasNext() ? it.next() : null;
        }
        return value;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a BigDecimal, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null
     * @return a String representing the single value of the parameter
     */
    public String getParameterAsString(final String name, final String defaultValue) {
        var svalue = CoerceUtils.asString(this.singleValue(name));
        return svalue == null ? defaultValue : svalue;
    }

    /**
     * Sets an enum's constant by its code ({@link Coded#codeOf}: its name in lower camel case, or the code the enum
     * gives it), as a person reads and keeps the address; {@code null} takes the parameter away.
     */
    public void setParameter(final String name, final Enum<?> value) {
        setParameter(name, value == null ? null : Coded.codeOf(value));
    }

    /**
     * The constant of {@code type} whose code ({@link Coded#codeOf}) the parameter holds; {@code defaultValue} when
     * there is none, or a code no constant has: an address is the user's to type.
     */
    public <E extends Enum<E>> E getParameterAsEnum(final String name, final Class<E> type, final E defaultValue) {
        var constant = Coded.of(type.getEnumConstants(), getParameterAsString(name, null));
        return constant == null ? defaultValue : constant;
    }

    /** Sets a day, ISO 8601 ({@code 2026-12-29}; {@link IsoText}); {@code null} takes the parameter away. */
    public void setParameter(final String name, final LocalDate value) {
        setParameter(name, IsoText.of(value));
    }

    /** Sets a moment of a day, with its seconds ({@code 2026-12-29T09:30:00}); {@code null} takes the parameter away. */
    public void setParameter(final String name, final LocalDateTime value) {
        setParameter(name, IsoText.of(value));
    }

    /** Sets a time of day, with its seconds ({@code 09:30:00}); {@code null} takes the parameter away. */
    public void setParameter(final String name, final LocalTime value) {
        setParameter(name, IsoText.of(value));
    }

    /**
     * The day the parameter holds ({@code 2026-12-29}); {@code defaultValue} when there is none, or a text that is no
     * real day ({@code 2026-13-45}): an address is the user's to type.
     */
    public LocalDate getParameterAsDate(final String name, final LocalDate defaultValue) {
        var value = IsoText.date(getParameterAsString(name, null));
        return value == null ? defaultValue : value;
    }

    /** The moment the parameter holds, its seconds optional; {@code defaultValue} for none or one that is no moment. */
    public LocalDateTime getParameterAsDateTime(final String name, final LocalDateTime defaultValue) {
        var value = IsoText.dateTime(getParameterAsString(name, null));
        return value == null ? defaultValue : value;
    }

    /** The time the parameter holds, its seconds optional; {@code defaultValue} for none or one that is no time. */
    public LocalTime getParameterAsTime(final String name, final LocalTime defaultValue) {
        var value = IsoText.time(getParameterAsString(name, null));
        return value == null ? defaultValue : value;
    }

    /**
     * Sets a list's page, counted from 1 as a person counts: the first page (and any before it) takes the parameter
     * away, so the address of the first page names none.
     */
    public void setPageParameter(final String name, final int page) {
        setParameter(name, page > 1 ? Integer.valueOf(page) : null);
    }

    /**
     * The page the parameter holds, counted from 1, read from its digits alone: 1 when there is none, or a text that is
     * no page ({@code 0}, {@code -2}, {@code +5}, {@code x}). A number too large for a page reads as the largest one,
     * which the list brings to its last ({@code PageCount.clamp}): an address is the user's to type, and none of it is
     * worth a warning.
     */
    public int getParameterAsPage(final String name) {
        var value = this.singleValue(name);
        if (value instanceof Integer number) {
            return Math.max(1, number);
        }
        var text = value == null ? "" : CoerceUtils.asString(value);
        if (text == null || text.isEmpty()) {
            return 1;
        }
        long page = 0;
        for (int i = 0; i < text.length(); i++) {
            var c = text.charAt(i);
            if (c < '0' || c > '9') {
                return 1;
            }
            page = Math.min(Integer.MAX_VALUE, page * 10 + (c - '0'));
        }
        return page < 1 ? 1 : (int) page;
    }

    /**
     * Sets a list's order by its terms' codes, comma-separated ({@code petCount:desc,name}; {@link SortTerm#code()});
     * no terms take the parameter away.
     */
    public void setSortParameter(final String name, final List<? extends SortTerm<?>> terms) {
        if (terms == null || terms.isEmpty()) {
            setParameter(name, (String) null);
            return;
        }
        var codes = new ArrayList<String>();
        for (var term : terms) {
            codes.add(term.code());
        }
        setParameter(name, String.join(",", codes));
    }

    /**
     * The terms of the order the parameter holds, over {@code fields}: those that do not read (a field without the
     * code, another direction), and a field a second time, are dropped, and at most {@code max} kept; none when it is
     * absent. An address is the user's to type.
     */
    public <F extends Enum<F>> List<SortTerm<F>> getParameterAsSort(final String name, final Class<F> fields,
            final int max) {
        var text = getParameterAsString(name, null);
        var terms = new ArrayList<SortTerm<F>>();
        if (text == null) {
            return List.copyOf(terms);
        }
        var seen = new HashSet<F>();
        for (var part : text.split(",")) {
            var term = SortTerm.ofCode(part, fields.getEnumConstants());
            if (term != null && terms.size() < max && seen.add(term.field())) {
                terms.add(term);
            }
        }
        return List.copyOf(terms);
    }

    /**
     * <p>
     * Returns the value of a request parameter as a BigDecimal, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public BigDecimal getParameterAsBigDecimal(final String name, final BigDecimal defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof BigDecimal v) {
            return v;
        }

        if (value != null) {
            try {
                return new BigDecimal(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Double, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Double getParameterAsDouble(final String name, final Double defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Double v) {
            return v;
        }

        if (value != null) {
            try {
                return Double.valueOf(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Float, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Float getParameterAsFloat(final String name, final Float defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Float v) {
            return v;
        }

        if (value != null) {
            try {
                return Float.valueOf(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a BigInteger, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public BigInteger getParameterAsBigInteger(final String name, final BigInteger defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof BigInteger v) {
            return v;
        }

        if (value != null) {
            try {
                return new BigInteger(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Long, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Long getParameterAsLong(final String name, final Long defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Long v) {
            return v;
        }

        if (value != null) {
            try {
                return Long.valueOf(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Integer, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Integer getParameterAsInteger(final String name, final Integer defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Integer v) {
            return v;
        }

        if (value != null) {
            try {
                return Integer.valueOf(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Short, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Short getParameterAsShort(final String name, final Short defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Short v) {
            return v;
        }

        if (value != null) {
            try {
                return Short.valueOf(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Byte, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Byte getParameterAsByte(final String name, final Byte defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Byte v) {
            return v;
        }

        if (value != null) {
            try {
                return Byte.valueOf(CoerceUtils.asString(value));
            } catch (NumberFormatException exn) {
                LOG.warn("NumberFormatException: {}", exn.getMessage());
            }
        }

        return defaultValue;
    }

    /**
     * <p>
     * Returns the value of a request parameter as a Character, or null if the parameter does not exist.
     * </p>
     * <p>
     * You should only use this method when you are sure the parameter has only one value. If the parameter might have
     * more than one value, use getParameterValues(java.lang.String).
     * </p>
     * <p>
     * If you use this method with a multivalued parameter, the value returned is equal to the first value in the array.
     * </p>
     *
     * @param name         a String specifying the name of the parameter
     * @param defaultValue a default value to be returned case current value is null or a invalid conversion
     * @return a String representing the single value of the parameter
     */
    public Character getParameterAsCharacter(final String name, final Character defaultValue) {
        var value = this.singleValue(name);

        if (value instanceof Character v) {
            return v;
        }

        if (value != null) {
            String svalue = CoerceUtils.asString(value);
            return StringUtils.isBlank(svalue) ? defaultValue : Character.valueOf(svalue.charAt(0));
        }

        return defaultValue;
    }

    /**
     * Returns the query string that is contained in the request path after the path walking.
     *
     * @return a String containing the query string.
     */
    public String getQueryString() {
        if (this.parameters.size() == 0) {
            return "";
        }

        QueryStringBuilder builder = new QueryStringBuilder();
        builder.append(this.parameters);
        return builder.toString();
    }

    /**
     * Whether this intent goes through {@code place}: it is the intent's place or one of the places above it, from the
     * root down. A place appears in a path once, so a guard over several places asks for the one it guards, and a shell
     * for the section a screen belongs to.
     */
    public boolean goesThrough(CubePlace place) {
        return place != null && this.place != null && this.place.getPath().contains(place);
    }

    /**
     * The address of this intent: the place's name ({@code unknown} with none), then its parameters, as
     * {@link CubeApplication#flip(String)} takes it.
     */
    @Override
    public String toString() {
        var placeName = this.place != null ? this.place.getName() : "unknown";
        String queryString = this.getQueryString();
        if (StringUtils.isBlank(queryString)) {
            return placeName;
        } else {
            return placeName + '?' + queryString;
        }
    }

}
