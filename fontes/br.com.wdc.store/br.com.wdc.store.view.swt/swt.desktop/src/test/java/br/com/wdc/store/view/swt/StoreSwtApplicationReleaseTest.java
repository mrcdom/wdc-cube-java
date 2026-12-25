package br.com.wdc.store.view.swt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.scheme.Tables;

/**
 * Closing the window releases the application, and with it the API session of its sign-in. The shell is never opened:
 * nothing shows on the screen. Without a display (a build machine with no screen) the test is skipped.
 */
public class StoreSwtApplicationReleaseTest {

    private final Defer cleanUp = new Defer();
    private Path workDir;
    private Display display;

    @Before
    public void setUp() throws Exception {
        try {
            display = Display.getDefault();
        } catch (SWTError | UnsatisfiedLinkError noDisplay) {
            assumeNoException("no display to draw on", noDisplay);
        }
        workDir = Files.createTempDirectory("swt-release");
        Files.createDirectories(workDir.resolve("config"));
        Files.writeString(workDir.resolve("config/application.toml"), """
                [database]
                url = "jdbc:h2:mem:swt-release;DB_CLOSE_DELAY=-1"
                username = "sa"
                password = "sa"
                reset = true
                """);
        new StoreSwtMain(workDir).init(cleanUp);
    }

    @After
    public void tearDown() throws Exception {
        cleanUp.run();
        if (display != null && !display.isDisposed()) {
            display.dispose();
        }
        if (workDir != null) {
            try (var paths = Files.walk(workDir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }

    @Test
    public void releasingTheApplication_endsTheSessionOfItsSignIn() {
        var shell = new Shell(display, SWT.SHELL_TRIM);
        var app = new StoreSwtApplication(display, shell);
        var signedIn = app.getSession().signIn("jdoe", "jdoe");
        var userId = signedIn.user().id();
        assertTrue("the sign-in opens a session", sessionsOf(userId) > 0);

        app.release();

        assertEquals("the released application leaves no session open", 0, sessionsOf(userId));
        shell.dispose();
    }

    private static int sessionsOf(Long userId) {
        return StoreDSLContext.BEAN.get()
                .fetchCount(Tables.EN_USER_SESSION, Tables.EN_USER_SESSION.USERID.eq(userId));
    }

}
