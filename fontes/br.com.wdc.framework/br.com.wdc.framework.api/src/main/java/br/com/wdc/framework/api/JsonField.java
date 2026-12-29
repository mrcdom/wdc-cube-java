package br.com.wdc.framework.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A component of a {@link JsonRecord} that does not follow the defaults: another name in the JSON, a value required,
 * or a {@code null} left out. The OpenAPI document reads the same annotation, so it names and requires what the codec
 * does.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface JsonField {

    /** The name in the JSON; the component's name when blank. */
    String name() default "";

    /**
     * Whether the value is required: missing, {@code null} or a blank text, it is refused with
     * {@link Api.Error#INVALID_INPUT} both when the codec writes and when it reads ({@link Codecs#required}).
     */
    boolean required() default false;

    /** Whether a {@code null} is left out when written, rather than written as {@code null}. */
    boolean omitNull() default false;

    /**
     * Whether {@code null} is a value of its own: a list absent or {@code null} reads as {@code null}, not as an empty
     * list, and {@code []} as an empty list. A change whose list may be left out declares it ("{@code null}: the items
     * stay as they are"). The OpenAPI property is nullable. Not with {@link #required()}.
     */
    boolean nullable() default false;

}
