package br.com.wdc.framework.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A record whose {@link JsonCodec} is generated from its components, at compile time, by the framework's annotation
 * processor ({@code framework-api-processor}): plain Java with no reflection, so it compiles to TeaVM like a codec
 * written by hand. The codec is a class of the record's package named by the record's place, its enclosing types'
 * names and its own followed by {@code Codec} ({@code ProductStructs.ProductItem} → {@code ProductStructsProductItemCodec}),
 * and the record hands it out:
 *
 * <pre>{@code
 * @JsonRecord
 * public record ProductItem(Long id, String name) {
 *     public static final JsonCodec<ProductItem> CODEC = ProductStructsProductItemCodec.INSTANCE;
 * }
 * }</pre>
 *
 * <p>
 * Each component goes under its name, unless {@link JsonField#name()} gives another; {@code null} writes
 * {@code null}, unless {@link JsonField#omitNull()}; a name the record has no component for is skipped; a list absent
 * or {@code null} reads as an empty list (as {@code null} when it is {@link JsonField#nullable()}), and a list never holds {@code null}: a {@code null} item is the field
 * missing ({@link Api.Error#INVALID_INPUT}). A component is a text, a {@code Long}, an {@code Integer}, a
 * {@code Boolean}, a {@code Double}, {@code byte[]}, a {@code LocalDate}, a {@code LocalDateTime}, a
 * {@code LocalTime} (ISO text, {@link Codecs#DATE}), a {@code SortTerm}, an enum (its own {@code CODEC} when it has
 * one), a type with a static {@code CODEC} (another record, generated or written by hand), or a {@code List} of any of
 * them; anything else is a compile error on the component, and its record keeps a codec written by hand.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface JsonRecord {

    /**
     * What the record is, for the message that refuses a {@link JsonField#required() required} field missing:
     * {@code "the credentials"} in "The field 'proof' of the credentials is required". By default the record's name in
     * words: {@code PurchaseLine} → {@code "the purchase line"}.
     */
    String what() default "";

}
