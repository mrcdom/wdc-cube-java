package br.com.wdc.framework.domain.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import org.junit.Test;

/** The configuration file: sections, quoted values, lists on one line, and the default for whatever is not there. */
public class AppConfigTest {

    private static AppConfig of(String toml) throws IOException {
        var dir = Files.createTempDirectory("app-config");
        var file = dir.resolve("application.toml");
        Files.writeString(file, toml);
        try {
            return AppConfig.load(file);
        } finally {
            Files.delete(file);
            Files.delete(dir);
        }
    }

    @Test
    public void aByteOrderMarkAtTheStart_isNotPartOfTheFirstKey() throws IOException {
        var config = of("\uFEFFname = \"store\"\n");
        assertEquals("store", config.get("name"));
    }

    @Test
    public void listOnOneLine() throws IOException {
        var config = of("""
                [cluster]
                peers = ["ws://store-a:8080", 'ws://store-b:8080' ,"ws://store-c:8080"]
                """);
        assertEquals(List.of("ws://store-a:8080", "ws://store-b:8080", "ws://store-c:8080"),
                config.getList("cluster.peers"));
    }

    @Test
    public void listAsCommaSeparatedString() throws IOException {
        var config = of("peers = \"ws://a:8080, ws://b:8080\"\n");
        assertEquals(List.of("ws://a:8080", "ws://b:8080"), config.getList("peers"));
    }

    @Test
    public void missingOrEmptyList() throws IOException {
        var config = of("empty = []\n");
        assertEquals(List.of(), config.getList("empty"));
        assertEquals(List.of(), config.getList("missing"));
    }

    @Test
    public void aKey_isReadUnderItsSection_andBeforeAnySectionByItsNameAlone() throws IOException {
        var config = of("""
                # a comment
                name = "store"

                [ server ]
                  port = 9123
                host=example.org
                # another comment
                [security]
                jwt.secret = "a=b"
                """);

        assertEquals("store", config.get("name"));
        assertEquals("9123", config.get("server.port"));
        assertEquals("example.org", config.get("server.host"));
        assertEquals("the value starts after the first equals sign", "a=b", config.get("security.jwt.secret"));
        assertNull(config.get("port"));
        assertNull(config.get("server.name"));
    }

    @Test
    public void quotes_areTakenOffAValue_onlyWhenTheyEncloseIt() throws IOException {
        var config = of("""
                [text]
                empty = ""
                one = "
                open = "left
                inner = say "hi" now
                """);

        assertEquals("", config.get("text.empty"));
        assertEquals("one quote alone encloses nothing", "\"", config.get("text.one"));
        assertEquals("\"left", config.get("text.open"));
        assertEquals("say \"hi\" now", config.get("text.inner"));
    }

    @Test
    public void singleQuotes_areTakenOffAValue_asDoubleOnesAre() throws IOException {
        var config = of("""
                [security]
                jwt.secret = 'a-long-secret'
                mixed = 'open"
                [cluster]
                peers = [' a:1 ', "b:2"]
                """);

        assertEquals("the quotes are no part of the secret", "a-long-secret", config.get("security.jwt.secret"));
        assertEquals("two different quotes enclose nothing", "'open\"", config.get("security.mixed"));
        assertEquals("an item is trimmed inside its quotes too", List.of("a:1", "b:2"), config.getList("cluster.peers"));
    }

    @Test
    public void aLineThatIsNoAssignment_isSkipped() throws IOException {
        var config = of("[server]\n= 5\njust words\nport = 1\n");

        assertNull("a line without a key defines nothing", config.get("server."));
        assertNull(config.get("server.just words"));
        assertEquals("1", config.get("server.port"));
    }

    @Test
    public void whatIsNotThere_orDoesNotRead_takesTheDefault() throws IOException {
        var config = of("[server]\nport = 9123\nworkers = many\nopen = TRUE\nclosed = yes\nhost = example.org\n");

        assertEquals(9123, config.getInt("server.port", 8080));
        assertEquals(8080, config.getInt("server.missing", 8080));
        assertEquals("not a number", 4, config.getInt("server.workers", 4));

        assertTrue("true in any case", config.getBoolean("server.open", false));
        assertFalse("only true is true", config.getBoolean("server.closed", true));
        assertTrue(config.getBoolean("server.missing", true));
        assertFalse(config.getBoolean("server.missing", false));

        assertEquals("example.org", config.get("server.host", "localhost"));
        assertEquals("localhost", config.get("server.missing", "localhost"));
    }

    @Test
    public void aList_isReadFromOneLine_withOrWithoutBrackets_inEitherQuotes() throws IOException {
        var config = of("""
                [cluster]
                peers = [ "ws://a:1/cluster", "ws://b:2/cluster" ,, "" ]
                one = "ws://only:1/cluster"
                bare = [a, b]
                commas = "https://a.example, https://b.example"
                single = ['x', "y"]
                none = []
                """);

        assertEquals("empty items are left out", List.of("ws://a:1/cluster", "ws://b:2/cluster"),
                config.getList("cluster.peers"));
        assertEquals(List.of("ws://only:1/cluster"), config.getList("cluster.one"));
        assertEquals(List.of("a", "b"), config.getList("cluster.bare"));
        assertEquals(List.of("https://a.example", "https://b.example"), config.getList("cluster.commas"));
        assertEquals(List.of("x", "y"), config.getList("cluster.single"));
        assertEquals(List.of(), config.getList("cluster.none"));
        assertEquals(List.of(), config.getList("cluster.missing"));
    }

    @Test
    public void anOverride_changesTheCopy_notTheConfigurationItCameFrom() throws IOException {
        var config = of("[server]\nport = 9123\n");

        var changed = config.withOverride("server.port", "1")
                .withOverride("server.host", "example.org");

        assertEquals(1, changed.getInt("server.port", 8080));
        assertEquals("example.org", changed.get("server.host"));
        assertEquals(9123, config.getInt("server.port", 8080));
        assertNull(config.get("server.host"));
    }

    @Test
    public void withoutAFile_theConfigurationIsRefused_namingIt() throws IOException {
        var missing = Files.createTempDirectory("no-config")
                .resolve("application.toml");

        var refused = assertThrows(IllegalStateException.class, () -> AppConfig.load(missing));

        assertEquals("Configuration file not found: " + missing.toAbsolutePath()
                .normalize(), refused.getMessage());
    }

    @Test
    public void aFileThatCannotBeRead_fails_insteadOfTakingTheDefaults() throws IOException {
        // a folder where the file should be: it exists, and it cannot be read as one
        var unreadable = Files.createDirectory(Files.createTempDirectory("bad-config")
                .resolve("application.toml"));

        var refused = assertThrows(IllegalStateException.class, () -> AppConfig.load(unreadable));

        assertEquals("Failed to read config file: " + unreadable.toAbsolutePath()
                .normalize(), refused.getMessage());
    }
}
