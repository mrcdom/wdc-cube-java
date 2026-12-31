package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.session.SignIn;
import br.com.wdc.framework.api.session.SignIn.Credentials;
import br.com.wdc.framework.api.session.SignInChallenge;
import br.com.wdc.framework.api.session.SignInChallenge.UserName;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.Statements;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * What a sign-in kept signed in asks the database. The challenge: the user and its nonce. The sign-in: the failure
 * counted ahead, the user, the nonce taken, the count cleared, the session, the user read again (a change committed
 * meanwhile ends the session), the persistent sign-in — and the answer greets the user read last.
 */
public class SignInStatementsTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private final Scram scram = new Scram(new JceCryptoProvider());

    @Test
    public void aSignIn_takesTwoStatementsForItsChallenge_andSevenForItself() {
        var actions = TestEnvironment.actions(ApiSession.ANONYMOUS);

        var challenge = Statements.of(() -> actions.run(new SignInChallenge()
                .withUser(new UserName("jdoe")))
                .challenge());
        assertEquals(challenge.sql()
                .toString(), 2, challenge.count());

        var given = challenge.result();
        var proof = scram.respond("jdoe", "jdoe", given.nonce(), given.salt(), given.iterations())
                .proof();
        var signIn = Statements.of(() -> actions.run(new SignIn()
                .withCredentials(new Credentials("jdoe", proof, given.nonce())))
                .signedIn());
        var sql = signIn.sql();
        assertEquals(sql.toString(), 7, signIn.count());
        assertEquals("the user read for the proof, and again once the session is made", 2, sql.stream()
                .filter(s -> s.toUpperCase()
                        .contains("EN_USER\" WHERE"))
                .count());
        assertEquals("the nonce taken and read in one statement", 1, sql.stream()
                .filter(s -> s.toUpperCase()
                        .contains("AUTH_NONCE"))
                .count());
        assertEquals(DBReset.JOHN_DOE_ID, signIn.result()
                .user()
                .id());
    }
}
