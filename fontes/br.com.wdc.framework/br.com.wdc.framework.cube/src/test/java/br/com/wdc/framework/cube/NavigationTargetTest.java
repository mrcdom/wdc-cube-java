package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.storage.ClientStorage;

/** The intent names where the navigation goes, for every step: a guard hands the refused address to the sign-in. */
public class NavigationTargetTest {

    static class App extends CubeApplication {

        boolean signedIn;

        final List<String> seen = new ArrayList<>();

        App() {
            super(Tree.ALL);
        }

        @Override
        public void updateHistory() {
            // NOOP
        }

        @Override
        public ClientStorage clientSessionStore() {
            return null;
        }

        @Override
        public ClientStorage clientPersistentStore() {
            return null;
        }
    }

    static class Plain extends AbstractCubePresenter<App, EmptyScope> {

        Plain(App app) {
            super(app, new EmptyScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            return true;
        }
    }

    /** Above the store's sections: sends whoever is not signed in to the sign-in, with where they were going. */
    static class Guard extends Plain {

        Guard(App app) {
            super(app);
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            app.seen.add(intent.toString());
            if (app.signedIn) {
                return true;
            }
            var signIn = new CubeIntent();
            signIn.setParameter("next", intent.toString());
            app.flip(Tree.SIGN_IN, signIn);
            return false;
        }
    }

    static class SignIn extends Plain {

        String next;

        CubePlace target;

        SignIn(App app) {
            super(app);
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            this.next = intent.getParameterAsString("next", null);
            this.target = intent.getPlace();
            return true;
        }
    }

    static final class Tree {
        static final CubePlace ROOT = CubePlace.root("root", Plain::new);
        static final CubePlace SIGN_IN = ROOT.child("sign-in", SignIn::new);
        static final CubePlace STORE = ROOT.child("store", Guard::new);
        static final CubePlace PETS = STORE.child("pets", Plain::new);
        static final CubePlace PET = PETS.child("pet", Plain::new);
        static final List<CubePlace> ALL = List.of(ROOT, SIGN_IN, STORE, PETS, PET);
    }

    private static SignIn signIn(App app) {
        return (SignIn) app.presenterMap.get(Tree.SIGN_IN.getId());
    }

    @Test
    public void aStepAboveTheTarget_readsTheTarget() {
        var app = new App();
        app.signedIn = true;

        assertTrue(app.flip("pet?unit=2&pet=7"));

        assertEquals(List.of("pet?unit=2&pet=7"), app.seen);
    }

    @Test
    public void theGuardHandsTheRefusedAddressToTheSignIn_whichGoesThereLater() {
        var app = new App();

        assertFalse(app.flip("pets?unit=2"));

        assertEquals("pets?unit=2", signIn(app).next);
        assertSame(Tree.SIGN_IN, app.getLastPlace());

        app.signedIn = true;
        assertTrue(app.flip(signIn(app).next));
        assertSame(Tree.PETS, app.getLastPlace());
    }

    @Test
    public void theGuardsOwnPlace_isAnAddressLikeAnyOther() {
        var app = new App();

        app.flip("store");

        assertEquals("store", signIn(app).next);

        app.signedIn = true;
        assertTrue(app.flip(signIn(app).next));
        assertSame(Tree.STORE, app.getLastPlace());
    }

    @Test
    public void afterARedirect_theTargetIsTheLatest() {
        var app = new App();

        app.flip("pets?unit=2");

        assertSame("the redirect is a navigation of its own", Tree.SIGN_IN, signIn(app).target);
    }

    @Test
    public void anIntentGoesThroughEachPlaceOfItsPath_andNoOther() {
        var intent = new CubeIntent();
        intent.setPlace(Tree.PET);

        assertTrue(intent.goesThrough(Tree.ROOT));
        assertTrue(intent.goesThrough(Tree.STORE));
        assertTrue(intent.goesThrough(Tree.PETS));
        assertTrue(intent.goesThrough(Tree.PET));
        assertFalse(intent.goesThrough(Tree.SIGN_IN));
        assertFalse(intent.goesThrough(null));
        assertFalse("no place, no path", new CubeIntent().goesThrough(Tree.ROOT));
    }
}
