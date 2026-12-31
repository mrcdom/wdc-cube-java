package br.com.wdc.framework.cube;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.cube.ClientFileException.Reason;

/**
 * The files the user chose, as a local host keeps them: the presenter reads what it wants of each, up to the most it
 * takes; and a download a scope offers is taken out of its field once it is fetched.
 */
public class ClientFilesTest {

    static final class FileScope extends Scope {
        public final DownloadProp download = downloadProp("download");
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void aKeptFile_isReadWhole_thenForgotten() throws Exception {
        var app = new CubePlaceTest.TestApp();
        var file = app.keepClientFile("a.txt", "text/plain", 5, () -> bytes("hello"));

        assertEquals("a.txt", file.name());
        assertArrayEquals(bytes("he"), app.clientFileHead(file, 2)
                .getThrows());
        assertArrayEquals(bytes("hello"), app.clientFile(file, 8)
                .getThrows());
        var again = assertThrows(ClientFileException.class, () -> app.clientFile(file, 8)
                .getThrows());
        assertEquals(Reason.GONE, again.reason());
    }

    @Test
    public void aFileLargerThanTheMost_isRefused_evenWhenItsSizeWasTold() throws Exception {
        var app = new CubePlaceTest.TestApp();
        var told = app.keepClientFile("big.txt", "text/plain", 9, () -> bytes("123456789"));
        assertEquals(Reason.TOO_LARGE, assertThrows(ClientFileException.class, () -> app.clientFile(told, 8)
                .getThrows())
                .reason());

        var lied = app.keepClientFile("small.txt", "text/plain", 3, () -> bytes("123456789"));
        assertEquals(Reason.TOO_LARGE, assertThrows(ClientFileException.class, () -> app.clientFile(lied, 8)
                .getThrows())
                .reason());
    }

    @Test
    public void aFileThatCannotBeRead_isUnreadable() {
        var app = new CubePlaceTest.TestApp();
        var file = app.keepClientFile("a.txt", "text/plain", 5, () -> {
            throw new java.io.IOException("the disk is gone");
        });
        assertEquals(Reason.UNREADABLE, assertThrows(ClientFileException.class, () -> app.clientFile(file, 8)
                .getThrows())
                .reason());
    }

    @Test
    public void theChosenFiles_areReadFromTheFormData() {
        var files = FormParam.files("p.files")
                .read(Map.of("p.files", List.of(Map.of("id", "f1", "name", "a.png", "size", 5.0, "type", "image/png"),
                        Map.of("id", "f2", "name", "b.txt", "size", 3.0))), null);
        assertEquals(List.of(new ChosenFile("f1", "a.png", 5, "image/png"), new ChosenFile("f2", "b.txt", 3, "")),
                files);
        assertTrue(files.get(0)
                .isOfType("image/*"));
        assertTrue(!files.get(1)
                .isOfType("image/*"));
    }

    @Test
    public void chosenFilesThatAreNot_areTheClientsMistake() {
        var files = FormParam.files("p.files");
        for (Object value : new Object[] { "a.txt", List.of(Map.of("name", "a.txt", "size", 1.0)),
                List.of(Map.of("id", "f1", "name", "a.txt", "size", -1.0)),
                List.of(Map.of("id", "f1", "name", "a.txt", "size", "big")) }) {
            assertThrows(String.valueOf(value), ClientInputException.class, () -> files.read(Map.of("p.files", value),
                    null));
        }
        var one = FormParam.file("p.file");
        var two = List.of(Map.of("id", "f1", "name", "a", "size", 1.0), Map.of("id", "f2", "name", "b", "size", 1.0));
        assertThrows(ClientInputException.class, () -> one.read(Map.of("p.file", two), null));
    }

    @Test
    public void aDownload_isTakenOutOfItsField_onceFetched_butNotOneThatReplacedIt() {
        var scope = new FileScope();
        var first = Download.of("a.txt", "text/plain", bytes("a"));
        scope.download.set(first);
        first.fetched();
        assertNull(scope.download.get());

        var second = Download.of("b.txt", "text/plain", bytes("b"));
        var third = Download.of("c.txt", "text/plain", bytes("c"));
        scope.download.set(second);
        scope.download.set(third);
        second.fetched();
        assertSame(third, scope.download.get());
    }
}
