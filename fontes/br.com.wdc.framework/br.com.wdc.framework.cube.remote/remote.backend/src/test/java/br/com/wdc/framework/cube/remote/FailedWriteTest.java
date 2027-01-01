package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * A message that fails while it is written, or is kept from going, goes nowhere, so nothing it took is taken as given
 * to the client: each view it wrote goes again whole, and the storage's changes wait for the next message.
 */
public class FailedWriteTest {

    public static class CountScope extends Scope {
        public static final String CLASS_ID = "count";
        public final Prop<Integer> count = prop("count", 0);
    }

    /** A value whose writing fails. */
    public record Broken(String name) {
        @Override
        public String name() {
            throw new IllegalStateException("cannot be written");
        }
    }

    public static class BrokenScope extends Scope {
        public static final String CLASS_ID = "broken";
        public final Prop<Broken> value = prop("value", new Broken("x"));
    }

    private static JsonObject write(RemoteViewImpl view) {
        var json = new JsonStreamWriter();
        view.writeScope(json);
        var text = json.result();
        return text.isEmpty() ? null : JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    public void aViewWrittenInAMessageThatFailed_goesAgainWhole() {
        var app = new FakeApp();
        var support = HostActionsOneAtATimeTest.supportOf(app);
        var counter = new CountScope();
        var counterView = app.viewOf(counter);
        var brokenView = app.viewOf(new BrokenScope());
        support.putView(counterView);
        support.putView(brokenView);
        write(counterView); // the client has the counter

        counter.count.set(1);
        assertThrows(RuntimeException.class, () -> support.writeAndSendResponse(null, null, List.of(counterView, brokenView),
                app.navigationsStarted()));

        var next = write(counterView);
        assertFalse("whole, not a patch of what changed after the failed message", next.has("~"));
        assertEquals(1, next.get("count").getAsInt());
    }

    @Test
    public void aMessageBuiltWhileANavigationStarted_doesNotGo_andItsViewsGoAgainWhole() {
        var app = new FakeApp();
        var support = HostActionsOneAtATimeTest.supportOf(app);
        var counter = new CountScope();
        var counterView = app.viewOf(counter);
        support.putView(counterView);
        write(counterView); // the client has the counter

        counter.count.set(1);
        // the count read when the screen was checked: a navigation started since
        assertFalse(support.writeAndSendResponse(null, null, List.of(counterView), app.navigationsStarted() + 1));

        var next = write(counterView);
        assertFalse("whole, not a patch", next.has("~"));
        assertEquals(1, next.get("count").getAsInt());
    }

    @Test
    public void theStorageChangesOfAMessageThatFailed_waitForTheNext_andALaterChangeWins() {
        var storage = new RemoteClientStorage();
        var security = new RemoteDataSecurity();
        security.useKey(new byte[32]);
        storage.init(security);
        storage.session()
                .set("a", "1");
        storage.session()
                .set("b", "1");

        var taken = storage.takeChanges();
        assertNull("taken", storage.takeChanges());

        storage.session()
                .set("b", "2"); // recorded again before the failed message is put back
        storage.putBack(taken);

        var next = storage.takeChanges();
        assertEquals(Map.of("a", "1", "b", "2"), next.get(RemoteClientStorage.SESSION));
        assertTrue(security.b64Decipher(storage.wireValue("1"))
                .equals("1"));
    }
}
