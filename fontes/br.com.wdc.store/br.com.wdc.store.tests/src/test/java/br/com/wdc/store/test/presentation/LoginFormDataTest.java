package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The login's event dispatched from its form data, as a remote client sends it: the password goes ciphered and the
 * presentation deciphers it through its host before signing in.
 */
public class LoginFormDataTest extends BasePresentationTest {

    @Test
    public void theLoginsFormData_withThePasswordCiphered_signsIn() {
        new LoginKeys(this.app).flip();
        var loginView = LoginViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));

        Map<String, Object> formData = new HashMap<>();
        formData.put("p.userName", "admin");
        formData.put("p.password", Base64.getEncoder()
                .encodeToString("admin".getBytes(StandardCharsets.UTF_8)));
        loginView.scope.dispatch(1, formData);

        assertNotNull("signed in", this.app.user());
        assertEquals(java.util.List.of("ADMIN"), this.app.user()
                .roles());
    }
}
