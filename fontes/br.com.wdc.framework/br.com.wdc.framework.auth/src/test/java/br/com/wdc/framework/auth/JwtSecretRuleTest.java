package br.com.wdc.framework.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** A JWT secret is at least 32 bytes and none of the public texts, and the sign-in's settings refuse another. */
public class JwtSecretRuleTest {

    @Test
    public void aJwtSecret_mustBeLongEnough_andNotThePublicTexts() {
        assertThrows(IllegalStateException.class, () -> JwtSecretRule.require(null));
        assertThrows(IllegalStateException.class, () -> JwtSecretRule.require("  "));
        assertThrows(IllegalStateException.class, () -> JwtSecretRule.require("x".repeat(31)));
        // the example the configuration shows, with the spaces a copy may bring: refused as the example's
        var example = assertThrows(IllegalStateException.class, () -> JwtSecretRule.require("  a-long-random-secret "));
        assertTrue(example.getMessage(), example.getMessage()
                .contains("the example's"));
        var secret = "x".repeat(JwtSecretRule.MIN_BYTES);
        assertEquals(secret, JwtSecretRule.require(secret));

        // none: said so, whether absent, empty or blank
        for (var none : Arrays.asList(null, "", "   ")) {
            var refused = assertThrows(IllegalStateException.class, () -> JwtSecretRule.require(none));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains("is not set"));
        }
        // bytes, not characters: sixteen two-byte letters are enough, fifteen and one more are not
        assertEquals("é".repeat(16), JwtSecretRule.require("é".repeat(16)));
        for (var tooShort : List.of("s3cret", "0123456789abcdef0123456789abcde", "é".repeat(15) + "x")) {
            var refused = assertThrows(tooShort, IllegalStateException.class, () -> JwtSecretRule.require(tooShort));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains("security.jwt.secret"));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains("32 bytes"));
            assertFalse("the value does not go to the log", refused.getMessage()
                    .contains(tooShort));
        }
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
        // and take one that follows the rule
        new AuthSettings(new EvictionScheduleTest.NoUsers(), "0123456789abcdef0123456789abcdef", () -> null,
                new EvictionScheduleTest.RecordingScheduler());
    }
}
