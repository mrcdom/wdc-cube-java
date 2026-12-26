package br.com.wdc.framework.domain.projection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.domain.exception.InvalidRequestException;

/** A slice number is a JSON integer, not negative: anything else is refused, never read leniently. */
public class ProjectionCollectionCodecTest {

    private static int slice(String json) {
        return ProjectionCollectionCodec.readSliceNumber(new JsonStreamReader(json), "limit");
    }

    @Test
    public void readSliceNumber_takesANonNegativeJsonInteger() {
        assertEquals(0, slice("0"));
        assertEquals(25, slice("25"));
    }

    @Test
    public void readSliceNumber_refusesWhatIsNotOne() {
        for (var json : List.of("null", "\"10\"", "true", "2.5", "-1", "{}")) {
            assertThrows(json, InvalidRequestException.class, () -> slice(json));
        }
    }
}
