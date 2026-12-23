package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.Assume;
import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * The conformance fixtures here are a copy of the reference set, which the published TypeScript bridge carries in its
 * {@code conformance/} folder: a fixture is written there first. Given the reference folder (the system property
 * {@code wdc.conformance.reference}, or the environment variable {@code WDC_CONFORMANCE_REFERENCE}: the unpacked
 * package's {@code conformance/}, with {@code host/} and {@code client/}), every file of each side must be on the other,
 * with the same JSON. Without it, the test is skipped.
 */
public class FixturesMatchTheReferenceTest {

    private static final Path OURS = Path.of("../conformance");

    @Test
    public void everyFixtureIsTheReferencesOwn() throws IOException {
        var reference = referenceFolder();
        Assume.assumeTrue("no reference fixtures given (wdc.conformance.reference)", reference != null);

        var differences = new ArrayList<String>();
        for (var kind : List.of("host", "client")) {
            var ours = names(OURS.resolve(kind));
            var theirs = names(reference.resolve(kind));
            for (var name : new TreeSet<>(theirs)) {
                if (!ours.contains(name)) {
                    differences.add(kind + "/" + name + ": missing here");
                } else if (!read(OURS.resolve(kind).resolve(name)).equals(read(reference.resolve(kind).resolve(name)))) {
                    differences.add(kind + "/" + name + ": not the same");
                }
            }
            for (var name : ours) {
                if (!theirs.contains(name)) {
                    differences.add(kind + "/" + name + ": not in the reference");
                }
            }
        }
        assertEquals("the fixtures differ from " + reference, List.of(), differences);
    }

    private static Path referenceFolder() {
        var given = System.getProperty("wdc.conformance.reference", System.getenv("WDC_CONFORMANCE_REFERENCE"));
        if (given == null || given.isBlank()) {
            return null;
        }
        var folder = Path.of(given);
        assertTrue(folder + " has no host/ and client/", Files.isDirectory(folder.resolve("host"))
                && Files.isDirectory(folder.resolve("client")));
        return folder;
    }

    private static TreeSet<String> names(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            var out = new TreeSet<String>();
            files.map(file -> file.getFileName()
                    .toString())
                    .filter(name -> name.endsWith(".json"))
                    .forEach(out::add);
            return out;
        }
    }

    private static JsonElement read(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file));
    }
}
