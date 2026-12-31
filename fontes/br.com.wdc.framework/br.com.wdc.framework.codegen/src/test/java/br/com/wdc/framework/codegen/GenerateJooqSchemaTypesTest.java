package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.regex.Pattern;

import org.junit.Test;

/**
 * Each forced type's expression, compiled as jOOQ compiles it ({@link Pattern#COMMENTS}: its spaces ignored), against
 * every name a database gives the type, the long ones on their own: a generated schema alone does not show a long name
 * missed, since jOOQ also tries the short one ({@code timestamp}, PostgreSQL's {@code udt_name}).
 */
public class GenerateJooqSchemaTypesTest {

    private static boolean binds(String expression, String typeName) {
        return Pattern.compile(expression, Pattern.COMMENTS)
                .matcher(typeName)
                .matches();
    }

    @Test
    public void aTimestampWithoutTimeZone_isBound_byEachOfItsNames() {
        for (var name : new String[] { "timestamp", "TIMESTAMP(6)", "timestamp (3)", "timestamp without time zone",
                "TIMESTAMP(6) WITHOUT TIME ZONE", "timestamp(0) without time zone" }) {
            assertTrue(name, binds(GenerateJooqSchema.WALL_CLOCK_TYPES, name));
        }
        for (var name : new String[] { "timestamp with time zone", "timestamptz", "TIMESTAMP(6) WITH TIME ZONE" }) {
            assertFalse(name, binds(GenerateJooqSchema.WALL_CLOCK_TYPES, name));
        }
    }

    @Test
    public void aDay_isBound_andNothingElse() {
        assertTrue(binds(GenerateJooqSchema.DAY_TYPES, "date"));
        assertTrue(binds(GenerateJooqSchema.DAY_TYPES, "DATE"));
        assertFalse(binds(GenerateJooqSchema.DAY_TYPES, "datetime"));
    }

    @Test
    public void aColumnOfBytes_isBound_byEachOfItsNames() {
        for (var name : new String[] { "binary", "BINARY(16)", "varbinary", "VARBINARY(255)", "binary varying",
                "BINARY VARYING(64)", "longvarbinary", "blob", "binary large object", "BINARY LARGE OBJECT", "bytea" }) {
            assertTrue(name, binds(GenerateJooqSchema.BYTES_TYPES, name));
        }
        assertFalse(binds(GenerateJooqSchema.BYTES_TYPES, "character varying"));
    }

    @Test
    public void aSpaceWrittenAsItIs_wouldMissTheLongName() {
        // the form these expressions had: under COMMENTS its spaces are gone, so it reads "timestampwithouttimezone"
        assertFalse(binds("(?i)TIMESTAMP WITHOUT TIME ZONE", "timestamp without time zone"));
    }
}
