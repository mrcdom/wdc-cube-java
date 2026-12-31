package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import br.com.wdc.store.persistence.impl.repository.UserRepositoryImpl;

/** A user's stamp tells its parts apart by their lengths: no shift of text between them gives the same stamp. */
public class SessionStampTest {

    @Test
    public void partsThatShiftTheirText_giveAnotherStamp() {
        assertNotEquals(UserRepositoryImpl.sessionStampOf("ab", "c", "v"), UserRepositoryImpl.sessionStampOf("a", "bc",
                "v"));
        // a NUL, which once separated the parts, is text like any other
        assertNotEquals(UserRepositoryImpl.sessionStampOf("a\0b", "c", "v"), UserRepositoryImpl.sessionStampOf("a",
                "b\0c", "v"));
        assertEquals(UserRepositoryImpl.sessionStampOf("jdoe", "CUSTOMER", "v"), UserRepositoryImpl.sessionStampOf(
                "jdoe", "CUSTOMER", "v"));
    }
}
