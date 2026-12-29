package br.com.wdc.framework.api;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.lang.SortTerm;
import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

/** The codec the annotation processor writes for a {@link JsonRecord}: its defaults and a field's rules. */
public class JsonRecordTest {

    public enum Size {
        SMALL, LARGE
    }

    public enum Field {
        NAME, PRICE;

        /** An enum's own codec is the one used. */
        public static final JsonCodec<Field> CODEC = Codecs.enumOf(Field::valueOf);
    }

    @JsonRecord
    public record Part(String code, Integer count) {

        public static final JsonCodec<Part> CODEC = JsonRecordTestPartCodec.INSTANCE;

    }

    @JsonRecord
    public record Everything(
            String text,
            Long id,
            Integer count,
            Boolean active,
            Double price,
            byte[] image,
            LocalDate day,
            LocalDateTime moment,
            LocalTime time,
            Size size,
            Field field,
            SortTerm<Field> order,
            Part part,
            List<Part> parts,
            List<String> names,
            List<Long> ids) {

        public static final JsonCodec<Everything> CODEC = JsonRecordTestEverythingCodec.INSTANCE;

    }

    @JsonRecord(what = "the order")
    public record Order(
            @JsonField(required = true) String checkoutId,
            @JsonField(name = "qty") Integer quantity,
            @JsonField(omitNull = true) String note,
            @JsonField(required = true) List<Part> parts) {

        public static final JsonCodec<Order> CODEC = JsonRecordTestOrderCodec.INSTANCE;

    }

    @JsonRecord
    public record Change(
            String status,
            @JsonField(nullable = true) List<Part> parts) {

        public static final JsonCodec<Change> CODEC = JsonRecordTestChangeCodec.INSTANCE;

    }

    @JsonRecord
    public record NoteLine(@JsonField(required = true) String text) {

        public static final JsonCodec<NoteLine> CODEC = JsonRecordTestNoteLineCodec.INSTANCE;

    }

    @Test
    public void everyValue_goesUnderItsComponentsName_andComesBackTheSame() {
        var value = new Everything("a \"text\"", 7L, 3, true, 1.5, new byte[] { 1, 2, 3 }, LocalDate.of(2026, 12, 29),
                LocalDateTime.of(2026, 12, 29, 9, 30), LocalTime.of(9, 30), Size.LARGE, Field.PRICE,
                SortTerm.desc(Field.NAME), new Part("x", 1), List.of(new Part("y", 2), new Part("z", null)),
                List.of("n1", "n2"), List.of(4L, 5L));

        var json = write(Everything.CODEC, value);
        var back = read(Everything.CODEC, json);

        assertEquals("{\"text\":\"a \\\"text\\\"\",\"id\":7,\"count\":3,\"active\":true,\"price\":1.5,"
                + "\"image\":\"AQID\",\"day\":\"2026-12-29\",\"moment\":\"2026-12-29T09:30:00\",\"time\":\"09:30:00\","
                + "\"size\":\"LARGE\",\"field\":\"PRICE\",\"order\":\"NAME:desc\",\"part\":{\"code\":\"x\",\"count\":1},"
                + "\"parts\":[{\"code\":\"y\",\"count\":2},{\"code\":\"z\",\"count\":null}],\"names\":[\"n1\",\"n2\"],"
                + "\"ids\":[4,5]}", json);
        assertEquals(value.text(), back.text());
        assertEquals(value.id(), back.id());
        assertEquals(value.count(), back.count());
        assertEquals(value.active(), back.active());
        assertEquals(value.price(), back.price());
        assertArrayEquals(value.image(), back.image());
        assertEquals(value.day(), back.day());
        assertEquals(value.moment(), back.moment());
        assertEquals(value.time(), back.time());
        assertSame(Size.LARGE, back.size());
        assertSame(Field.PRICE, back.field());
        assertEquals(SortTerm.desc(Field.NAME), back.order());
        assertEquals(value.part(), back.part());
        assertEquals(value.parts(), back.parts());
        assertEquals(value.names(), back.names());
        assertEquals(value.ids(), back.ids());
    }

    @Test
    public void aNull_writesNull_andAnAbsentListReadsAsEmpty() {
        var json = write(Everything.CODEC, new Everything(null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null));

        assertEquals("{\"text\":null,\"id\":null,\"count\":null,\"active\":null,\"price\":null,\"image\":null,"
                + "\"day\":null,\"moment\":null,\"time\":null,\"size\":null,\"field\":null,\"order\":null,"
                + "\"part\":null,\"parts\":null,\"names\":null,\"ids\":null}", json);
        var back = read(Everything.CODEC, "{\"text\":\"t\",\"names\":null}");
        assertEquals("t", back.text());
        assertNull(back.id());
        assertEquals(List.of(), back.parts());
        assertEquals(List.of(), back.names());
        assertEquals(List.of(), back.ids());
        assertNull(read(Everything.CODEC, "null"));
    }

    @Test
    public void aNameTheRecordHasNot_isSkipped_whateverItHolds() {
        var back = read(Part.CODEC, "{\"older\":{\"a\":[1,{\"b\":2}]},\"code\":\"c\",\"newer\":[true],\"count\":4}");

        assertEquals(new Part("c", 4), back);
    }

    @Test
    public void aNameTheReaderDoesNotKnow_readsAsNull_forAnEnumAndASortTerm() {
        var back = read(Everything.CODEC, "{\"size\":\"HUGE\",\"order\":\"COLOR:desc\",\"day\":\"2026-13-45\"}");

        assertNull(back.size());
        assertNull(back.order());
        assertNull(back.day());
    }

    @Test
    public void aFieldsOwnName_isTheOneInTheJson() {
        var json = write(Order.CODEC, new Order("c1", 2, null, List.of()));

        assertEquals("{\"checkoutId\":\"c1\",\"qty\":2,\"parts\":[]}", json);
        assertEquals(Integer.valueOf(5), read(Order.CODEC, "{\"checkoutId\":\"c1\",\"qty\":5,\"parts\":[]}").quantity());
    }

    @Test
    public void aFieldThatOmitsNull_isLeftOut_onlyWhenNull() {
        assertEquals("{\"checkoutId\":\"c1\",\"qty\":null,\"note\":\"n\",\"parts\":[]}",
                write(Order.CODEC, new Order("c1", null, "n", List.of())));
    }

    @Test
    public void aRequiredField_missingNullOrBlank_isRefused_readingAndWriting() {
        assertRefused("The field 'checkoutId' of the order is required",
                () -> read(Order.CODEC, "{\"parts\":[]}"));
        assertRefused("The field 'checkoutId' of the order is required",
                () -> read(Order.CODEC, "{\"checkoutId\":\"  \",\"parts\":[]}"));
        assertRefused("The field 'parts' of the order is required",
                () -> read(Order.CODEC, "{\"checkoutId\":\"c1\"}"));
        assertRefused("The field 'checkoutId' of the order is required",
                () -> write(Order.CODEC, new Order(null, 1, null, List.of())));
        assertRefused("The field 'text' of the note line is required",
                () -> read(NoteLine.CODEC, "{}"));
    }

    @Test
    public void aNullItemOfAList_isTheFieldMissing() {
        assertRefused("The field 'parts' of the everything is required",
                () -> read(Everything.CODEC, "{\"parts\":[{\"code\":\"a\"},null]}"));
        assertRefused("The field 'names' of the everything is required",
                () -> write(Everything.CODEC, new Everything(null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, java.util.Arrays.asList("a", null), null)));
    }

    @Test
    public void aNullableList_absentOrNull_readsAsNull_andAnEmptyOneAsEmpty() {
        assertNull(read(Change.CODEC, "{\"status\":\"SENT\"}").parts());
        assertNull(read(Change.CODEC, "{\"status\":\"SENT\",\"parts\":null}").parts());
        assertEquals(List.of(), read(Change.CODEC, "{\"parts\":[]}").parts());
        assertEquals(List.of(new Part("a", 1)), read(Change.CODEC, "{\"parts\":[{\"code\":\"a\",\"count\":1}]}")
                .parts());
        assertEquals("{\"status\":\"SENT\",\"parts\":null}", write(Change.CODEC, new Change("SENT", null)));
        assertRefused("The field 'parts' of the change is required",
                () -> read(Change.CODEC, "{\"parts\":[null]}"));
    }

    private static void assertRefused(String message, org.junit.function.ThrowingRunnable call) {
        var refused = assertThrows(ApiException.class, call);
        assertSame(Api.Error.INVALID_INPUT, refused.error());
        assertEquals(message, refused.getMessage());
    }

    private static <T> String write(JsonCodec<T> codec, T value) {
        var out = new JsonStreamWriter();
        codec.write(out, value);
        return out.result();
    }

    private static <T> T read(JsonCodec<T> codec, String json) {
        return codec.read(new JsonStreamReader(json));
    }

}
