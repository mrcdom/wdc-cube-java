package br.com.wdc.framework.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A JWT secret is at least 32 bytes and none of the public texts, and the sign-in's settings refuse another. */
public class JwtSecretRuleTest {

    @Test
    public void aJwtSecret_mustBeLongEnough_andNotThePublicTexts() {
        assertThrows(IllegalStateException.class, () -> JwtSecretRule.require(null));
        assertThrows(IllegalStateException.class, () -> JwtSecretRule.require("  "));
        assertThrows(IllegalStateException.class, () -> JwtSecretRule.require("x".repeat(31)));
        assertThrows(IllegalStateException.class,
                () -> JwtSecretRule.require("wdc-store-jwt-s3cr3t-k3y-ch4ng3-1n-pr0duct10n"));
        // the example the configuration shows, with the spaces a copy may bring: refused as the example's
        var example = assertThrows(IllegalStateException.class, () -> JwtSecretRule.require("  a-long-random-secret "));
        assertTrue(example.getMessage(), example.getMessage()
                .contains("the example's"));
        var secret = "x".repeat(JwtSecretRule.MIN_BYTES);
        assertEquals(secret, JwtSecretRule.require(secret));
    }

    @Test
    public void anApplicationsOwnExample_isRefusedToo() {
        var own = "petshop-example-secret-0123456789abcdef";
        assertEquals(own, JwtSecretRule.require(own));
        var failure = assertThrows(IllegalStateException.class, () -> JwtSecretRule.require(" " + own, own));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("the example's"));
    }

    @Test
    public void theSignInSettings_refuseAWeakSecret() {
        AuthUsers users = null;
        assertThrows(IllegalStateException.class, () -> new AuthSettings(users, "short", () -> null, null));
        assertThrows(IllegalStateException.class,
                () -> new AuthSettings(users, "a-long-random-secret", () -> null, null));
    }
}
