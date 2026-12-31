package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.api.StoreApi;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.presentation.ApiErrorMessages;

/**
 * Every failure an action may answer has a text in the catalog, in every language: what the user reads when a
 * presenter shows it by its code. The list comes from the actions themselves — the errors each one declares, and those
 * of every action — so a new error without its text fails here.
 */
public class ApiErrorTextsTest {

    private static List<ApiError> everyError() {
        var errors = new LinkedHashSet<ApiError>(List.of(Api.Error.values()));
        for (var model : StoreApi.ALL) {
            errors.addAll(model.errors());
        }
        return new ArrayList<>(errors);
    }

    @Test
    public void everyErrorHasItsText_inEveryLanguage() {
        var missing = new ArrayList<String>();
        for (var error : everyError()) {
            var key = ApiErrorMessages.keyOf(error);
            for (var language : StoreMessages.LANGUAGES) {
                if (StoreMessages.text(language, key).equals(key)) {
                    missing.add(language + " " + key + " (" + error.code() + ")");
                }
            }
        }
        assertTrue("errors without a text: " + missing, missing.isEmpty());
    }

    @Test
    public void theKeyIsTheCodeInLowerCamelCase() {
        assertEquals("apiError.purchase.invalidItem", ApiErrorMessages.keyOf(PurchaseStructs.Error.INVALID_ITEM));
        assertEquals("apiError.api.sessionExpired", ApiErrorMessages.keyOf(Api.Error.SESSION_EXPIRED));
    }

    @Test
    public void theParamsAreTheArguments() {
        var failure = new ApiException(Api.Error.TOO_MANY_REQUESTS, Map.of("seconds", "37"));
        var message = ApiErrorMessages.of(failure);
        assertEquals(Map.of("seconds", "37"), message.args());
        // a failure brings its seconds only when the server said them: the text promises none
        assertEquals("Too many requests. Wait a moment and try again.", message.in("en-US"));
    }

}
