package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;

/** An application whose client is elsewhere installs one host, and its hooks go there; without one, each its default. */
public class ClientHostTest {

    static final class RecordingHost implements ClientHost {

        final List<String> calls = new ArrayList<>();
        final ClientStorage session = new InMemoryClientStorage();
        final ClientStorage persistent = new InMemoryClientStorage();

        @Override
        public void startOffTurn(Runnable call) {
            this.calls.add("startOffTurn");
            call.run();
        }

        @Override
        public ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head) {
            this.calls.add("requestClientFile " + file.name() + " " + limit + " " + head);
            return () -> new byte[0];
        }

        @Override
        public void deliveriesSettled() {
            this.calls.add("deliveriesSettled");
        }

        @Override
        public String decipherClientValue(String b64Text) {
            return "plain:" + b64Text;
        }

        @Override
        public ClientStorage sessionStore() {
            return this.session;
        }

        @Override
        public ClientStorage persistentStore() {
            return this.persistent;
        }

        @Override
        public void updateHistory() {
            this.calls.add("updateHistory");
        }

        @Override
        public String clientAddress() {
            return "203.0.113.7";
        }
    }

    static final class HostedApp extends CubeApplication {

        HostedApp(ClientHost host) {
            super(CubePlaceTest.Tree.ALL);
            if (host != null) {
                this.useHost(host);
            }
        }

        void installAgain(ClientHost host) {
            this.useHost(host);
        }

        void offTurn(Runnable call) {
            this.startOffTurn(call);
        }

        void settled() {
            this.deliveriesSettled();
        }
    }

    @Test
    public void theHooks_goToTheHostInstalled() throws Exception {
        var host = new RecordingHost();
        var app = new HostedApp(host);
        var ran = new boolean[1];

        app.offTurn(() -> ran[0] = true);
        app.settled();
        app.updateHistory();
        var read = app.requestClientFile(new ChosenFile("f1", "photo.png", 10, "image/png"), 100, true);

        assertEquals(List.of("startOffTurn", "deliveriesSettled", "updateHistory", "requestClientFile photo.png 100 true"),
                host.calls);
        assertEquals(true, ran[0]);
        assertEquals(0, read.get().length);
        assertEquals("plain:abc", app.decipherClientValue("abc"));
        assertSame(host.session, app.clientSessionStore());
        assertSame(host.persistent, app.clientPersistentStore());
        assertEquals("203.0.113.7", app.getClientAddress());
    }

    @Test
    public void withoutAHost_eachHookKeepsItsDefault() {
        var app = new HostedApp(null);

        assertNull(app.getClientAddress());
        assertSame(app.clientSessionStore(), app.clientSessionStore());
        app.clientPersistentStore()
                .set("k", "v");
        assertEquals("v", app.clientPersistentStore()
                .get("k"));
        app.updateHistory();
        app.settled();
    }

    @Test
    public void aSecondHost_isRefused() {
        var app = new HostedApp(new RecordingHost());

        var refused = assertThrows(IllegalStateException.class, () -> app.installAgain(new RecordingHost()));
        assertEquals("The application's host is installed already", refused.getMessage());
    }
}
