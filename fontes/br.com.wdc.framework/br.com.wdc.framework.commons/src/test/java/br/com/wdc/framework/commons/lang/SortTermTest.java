package br.com.wdc.framework.commons.lang;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.List;

import org.junit.Test;

/** A term of a list's order: how it is written and read, and how it goes from one enum of fields to another. */
public class SortTermTest {

    enum Sort {
        NAME, PET_COUNT, CREATED_AT
    }

    enum Field {
        CREATED_AT, NAME, PET_COUNT
    }

    enum Fewer {
        NAME
    }

    enum Period implements Coded {
        DAYS7("7d"), DAYS30("30d");

        private final String code;

        Period(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    @Test
    public void theWire_isTheName_andDescOnlyWhenDescending() {
        assertEquals("NAME", SortTerm.asc(Sort.NAME)
                .wire());
        assertEquals("PET_COUNT:desc", SortTerm.desc(Sort.PET_COUNT)
                .wire());
        assertEquals(SortTerm.desc(Sort.PET_COUNT), SortTerm.ofWire("PET_COUNT:desc", Sort.values()));
        assertEquals("no direction is ascending", SortTerm.asc(Sort.NAME), SortTerm.ofWire("NAME", Sort.values()));
        assertEquals(SortTerm.asc(Sort.NAME), SortTerm.ofWire("NAME:asc", Sort.values()));
    }

    @Test
    public void aTermWithSpacesAroundIt_isNoneOverTheWire_andAnAddressStripsThem() {
        for (var text : new String[] { " NAME", "NAME ", " NAME:asc " }) {
            assertNull(text, SortTerm.ofWire(text, Sort.values()));
        }
        assertEquals(SortTerm.asc(Sort.NAME), SortTerm.ofCode(" name ", Sort.values()));
    }

    @Test
    public void aTextThatIsNoTerm_readsAsNone() {
        for (var text : new String[] { "AGE", "NAME:up", "name", "NAME:", ":desc", "", "NAME:desc:asc" }) {
            assertNull(text, SortTerm.ofWire(text, Sort.values()));
        }
        assertNull(SortTerm.ofWire(null, Sort.values()));
    }

    @Test
    public void theAddress_writesTheFieldsCode() {
        assertEquals("petCount:desc", SortTerm.desc(Sort.PET_COUNT)
                .code());
        assertEquals("createdAt", SortTerm.asc(Sort.CREATED_AT)
                .code());
        assertEquals(SortTerm.desc(Sort.PET_COUNT), SortTerm.ofCode("petCount:desc", Sort.values()));
        assertNull("the address takes the code, not the name", SortTerm.ofCode("PET_COUNT", Sort.values()));
    }

    @Test
    public void as_goesToTheOtherEnumByName() {
        var terms = List.of(SortTerm.desc(Sort.PET_COUNT), SortTerm.asc(Sort.NAME));
        assertEquals(List.of(SortTerm.desc(Field.PET_COUNT), SortTerm.asc(Field.NAME)), SortTerm.as(terms, Field.class));
        assertEquals(List.of(), SortTerm.as(null, Field.class));
    }

    @Test
    public void as_toAnEnumWithoutTheName_isTheApplicationsMistake() {
        var thrown = assertThrows(IllegalStateException.class,
                () -> SortTerm.as(List.of(SortTerm.asc(Sort.PET_COUNT)), Fewer.class));
        assertEquals(true, thrown.getMessage()
                .contains("has no PET_COUNT"));
    }

    @Test
    public void aCode_isTheNameInLowerCamelCase_unlessTheEnumGivesItsOwn() {
        assertEquals("petCount", Coded.codeOf(Sort.PET_COUNT));
        assertEquals("name", Coded.codeOf(Sort.NAME));
        assertEquals("7d", Coded.codeOf(Period.DAYS7));
        assertEquals("days7", Coded.lowerCamel("DAYS7"));
        assertEquals("medicalNotes", Coded.lowerCamel("MEDICAL_NOTES"));
        assertEquals("aName", Coded.lowerCamel("aName"));
    }

    @Test
    public void aCode_readsItsConstant_andAnyOtherNone() {
        assertEquals(Sort.PET_COUNT, Coded.of(Sort.values(), "petCount"));
        assertEquals(Sort.PET_COUNT, Coded.of(Sort.values(), " petCount "));
        assertEquals(Period.DAYS30, Coded.of(Period.values(), "30d"));
        assertNull(Coded.of(Period.values(), "days30"));
        assertNull(Coded.of(Sort.values(), "PET_COUNT"));
        assertNull(Coded.of(Sort.values(), null));
    }
}
