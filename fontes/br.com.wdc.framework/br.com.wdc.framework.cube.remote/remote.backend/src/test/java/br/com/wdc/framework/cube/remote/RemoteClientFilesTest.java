package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.google.gson.stream.JsonWriter;

import br.com.wdc.framework.commons.gson.JsonExtensibleObjectOutput;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ClientFileException;
import br.com.wdc.framework.cube.ClientFileException.Reason;

/**
 * The reads of the client's files: a read waits for its pieces, kept alive by a piece of any file of the session, and
 * fails when the connection that had to send them ends.
 */
public class RemoteClientFilesTest {

    private static final ChosenFile FILE = new ChosenFile("f1", "a.txt", 5, "text/plain");

    private static ByteBuffer frame(long request, boolean last, String piece) {
        var header = ("{\"request\":" + request + ",\"last\":" + last + "}").getBytes(StandardCharsets.UTF_8);
        var bytes = piece.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + header.length + bytes.length)
                .putInt(header.length)
                .put(header)
                .put(bytes)
                .flip();
    }

    @Test
    public void aReadIsAskedForInTheNextMessageAndTakesItsPieces() throws Exception {
        var flushes = new int[1];
        var files = new RemoteClientFiles(() -> flushes[0]++);
        var read = files.request(FILE, 8, false);
        assertEquals("the host is told to write", 1, flushes[0]);
        assertTrue(files.hasRequestsDue());

        var out = new StringWriter();
        var json = new JsonExtensibleObjectOutput(new JsonWriter(out));
        json.beginObject();
        files.writeRequests(json, files.takeRequests());
        json.endObject();
        json.flush();
        assertEquals("{\"fileRequests\":[{\"request\":1,\"id\":\"f1\",\"limit\":8}]}", out.toString());
        assertFalse("asked once", files.hasRequestsDue());

        files.receive(frame(1, false, "hel"));
        files.receive(frame(1, true, "lo"));
        assertEquals("hello", new String(read.getThrows(), StandardCharsets.UTF_8));
    }

    @Test
    public void aRequestWhoseMessageDidNotGo_isPutBack_forTheNextOne() {
        var files = new RemoteClientFiles(() -> {
        });
        files.request(FILE, 8, false);

        var taken = files.takeRequests();
        assertFalse(files.hasRequestsDue());
        taken.putBack();

        assertTrue("asked again by the next message", files.hasRequestsDue());
    }

    @Test
    public void aReadThatEndedMeanwhile_isNotPutBack() throws Exception {
        var files = new RemoteClientFiles(() -> {
        });
        var read = files.request(FILE, 8, false);
        var taken = files.takeRequests();
        files.receive(frame(1, true, "hello"));
        read.getThrows();

        taken.putBack();

        assertFalse(files.hasRequestsDue());
    }

    private static ByteBuffer frame(String header, String piece) {
        var head = header.getBytes(StandardCharsets.UTF_8);
        var bytes = piece.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + head.length + bytes.length)
                .putInt(head.length)
                .put(head)
                .put(bytes)
                .flip();
    }

    @Test
    public void aPieceOfOneFile_keepsTheReadsWaitingBehindItAlive() throws Exception {
        var files = new RemoteClientFiles(() -> {
        }, 300);
        var first = files.request(FILE, 64, false);
        var second = files.request(new ChosenFile("f2", "b.txt", 2, "text/plain"), 64, false);
        var waited = CompletableFuture.supplyAsync(() -> {
            try {
                return new String(second.getThrows(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return e.toString();
            }
        });
        // the first file comes slowly, for longer than a read waits; the second waits behind it all along
        for (int i = 0; i < 8; i++) {
            files.receive(frame(1, false, "x"));
            Thread.sleep(100);
        }
        files.receive(frame(1, true, "x"));
        assertEquals("xxxxxxxxx", new String(first.getThrows(), StandardCharsets.UTF_8));
        files.receive(frame(2, true, "ok"));
        assertEquals("ok", waited.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void aFrameWhoseLastIsNoBoolean_isDropped_beforeItsBytesCount() throws Exception {
        var files = new RemoteClientFiles(() -> {
        });
        var read = files.request(FILE, 8, false);
        files.receive(frame("{\"request\":1,\"last\":null}", "bad"));
        files.receive(frame("{\"request\":1,\"last\":[true]}", "bad"));
        files.receive(frame("{\"request\":1,\"last\":\"true\"}", "bad"));
        files.receive(frame("{\"request\":1,\"last\":1}", "bad"));
        files.receive(frame(1, true, "hello"));
        assertEquals("only the frames with a boolean last count", "hello",
                new String(read.getThrows(), StandardCharsets.UTF_8));
    }

    @Test
    public void aReadFailsWhenTheConnectionEnds() throws Exception {
        var files = new RemoteClientFiles(() -> {
        });
        var read = files.request(FILE, 8, false);
        var waited = CompletableFuture.supplyAsync(() -> {
            try {
                read.getThrows();
                return null;
            } catch (ClientFileException e) {
                return e.reason();
            } catch (Exception e) {
                return null;
            }
        });
        files.failAll("the connection ended");
        assertEquals(Reason.GONE, waited.get(5, TimeUnit.SECONDS));

        // what the client still sends of it is dropped
        files.receive(frame(1, true, "hello"));
        try {
            read.getThrows();
            fail("a failed read stays failed");
        } catch (ClientFileException e) {
            assertEquals(Reason.GONE, e.reason());
        }
    }
}
