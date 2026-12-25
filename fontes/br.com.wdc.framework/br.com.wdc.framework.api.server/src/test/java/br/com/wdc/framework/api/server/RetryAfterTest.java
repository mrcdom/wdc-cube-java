package br.com.wdc.framework.api.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiTransport;
import br.com.wdc.framework.api.HttpActionRunner;
import br.com.wdc.framework.api.server.sample.ItemQuery;

/**
 * A refusal for too many requests tells how long to wait: by its body's {@code seconds}, or, when the body says none
 * (a limit outside the action), by {@code Retry-After}.
 */
public class RetryAfterTest {

    private static ApiException refusedWith(String body, Map<String, String> headers) {
        var runner = new HttpActionRunner(call -> new ApiTransport.Response(429, "application/json",
                body.getBytes(StandardCharsets.UTF_8), headers));
        return assertThrows(ApiException.class, () -> runner.run(new ItemQuery().withItemId(1L)));
    }

    @Test
    public void aBodyWithoutSeconds_takesThemFromRetryAfter() {
        var refused = refusedWith("{\"code\":\"api.TOO_MANY_REQUESTS\",\"message\":\"Wait\"}",
                Map.of("Retry-After", "7"));

        assertEquals(Api.Error.TOO_MANY_REQUESTS, refused.error());
        assertEquals("7", refused.params()
                .get("seconds"));
    }

    @Test
    public void aBodyWithSeconds_keepsItsOwn() {
        var refused = refusedWith(
                "{\"code\":\"api.TOO_MANY_REQUESTS\",\"message\":\"Wait\",\"params\":{\"seconds\":\"3\"}}",
                Map.of("Retry-After", "7"));

        assertEquals("3", refused.params()
                .get("seconds"));
    }
}
