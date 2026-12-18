package br.com.wdc.framework.domain.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.PasswordUtil;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.security.ScramVerifier;

/** What the server stores for a password: a verifier that matches the password, and only it. */
public class PasswordVerifiersTest {

    private final Scram scram = new Scram(new JceCryptoProvider());

    @Test
    public void aStoredVerifierMatchesThePassword_itCameFrom() {
        var verifier = ScramVerifier.parse(PasswordVerifiers.fromPassword("secret"));
        assertNotNull(verifier);
        assertEquals(ScramVerifier.DEFAULT_ITERATIONS, verifier.iterations());
        assertEquals(ScramVerifier.SALT_SIZE, verifier.salt().length);
        assertTrue(scram.matches(verifier, "secret"));
        assertFalse(scram.matches(verifier, "Secret"));

        // a digest converts to the verifier its password would get
        var fromDigest = ScramVerifier.parse(PasswordVerifiers.fromDigest(PasswordUtil.hashPassword("secret", new JceCryptoProvider()) + "  "));
        assertTrue(scram.matches(fromDigest, "secret"));
    }
}
