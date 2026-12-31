package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import br.com.wdc.store.presentation.presenter.open.OpenKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.RestrictedKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartKeys;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/** The open and restricted guard places: the rule of each area, with no scope or view of their own. */
public class GuardPlacesTest extends BasePresentationTest {

    private Object rootContent() {
        return this.app.viewOf(this.app.getRootView().scope.content.get());
    }

    private void signIn() {
        new LoginKeys(this.app).flip();
        var login = LoginViewMock.cast(rootContent());
        login.scope.userName.set("admin");
        login.scope.onEnter.run("admin", "admin");
        HomeViewMock.cast(rootContent());
    }

    /** With no user signed in, a place of the restricted area shows the login. */
    @Test
    public void withoutAUser_aRestrictedPlace_goesToTheLogin() {
        new CartKeys(this.app).flip();

        LoginViewMock.cast(rootContent());
        assertSame(LoginKeys.PLACE, this.app.lastPlace());
    }

    /** With a user signed in, the login shows the Home itself, nothing inside it. */
    @Test
    public void withAUser_theLogin_goesToTheHome() {
        signIn();

        new LoginKeys(this.app).flip();

        var home = HomeViewMock.cast(rootContent());
        assertNull("the home itself, nothing inside it", home.scope.content.get());
        assertSame(HomeKeys.PLACE, this.app.lastPlace());
    }

    /** A guard place alone goes on to the default screen of the area its rule allows. */
    @Test
    public void theGuardsAlone_goOnToTheDefaultScreenOfTheirArea() {
        // no user: the restricted area sends to the open one, which shows the login
        this.app.flip(RestrictedKeys.PLACE.getName());
        LoginViewMock.cast(rootContent());
        this.app.flip(OpenKeys.PLACE.getName());
        LoginViewMock.cast(rootContent());

        signIn();
        this.app.flip(RestrictedKeys.PLACE.getName());
        HomeViewMock.cast(rootContent());
        // a signed-in user has no reason to be in the open area
        this.app.flip(OpenKeys.PLACE.getName());
        HomeViewMock.cast(rootContent());
        assertSame(HomeKeys.PLACE, this.app.lastPlace());
    }
}
