package br.com.wdc.framework.cube.remote.bridge.teavm;

import static org.junit.Assert.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import br.com.wdc.framework.commons.locale.ClientLocale;

/**
 * Runs every client fixture of {@code conformance/client/} against this bridge, on the JVM: the protocol's code — the
 * {@link ScopeCoordinator}, its {@link FlushRequestContext} and {@link ReconnectController} — runs as the TeaVM page
 * runs it, over a {@link FakeBrowser} (fake WebSockets, the page's time, the tab's storage and history, the
 * protocol's cryptography on the JVM), and the {@link ClientHarness} plays the host. What is left out is only the
 * browser's own side of {@link JsBrowser}, which the shell's browser checks see.
 */
@RunWith(Parameterized.class)
public class ClientConformanceTest {

    private static final Path FIXTURES = Path.of("..", "conformance", "client");

    @Parameters(name = "{0}")
    public static List<Object[]> fixtures() throws IOException {
        try (var files = Files.list(FIXTURES)) {
            var fixtures = new ArrayList<Object[]>();
            files.filter(file -> file.toString().endsWith(".json"))
                    .sorted()
                    .forEach(file -> fixtures.add(new Object[] { file.getFileName().toString() }));
            if (fixtures.isEmpty()) {
                throw new IllegalStateException("no client fixtures in " + FIXTURES.toAbsolutePath());
            }
            return fixtures;
        }
    }

    private final String file;

    public ClientConformanceTest(String file) {
        this.file = file;
    }

    @Test
    @SuppressWarnings("unchecked")
    public void runs() throws IOException {
        var fixture = JsonParser.parseObject(Files.readString(FIXTURES.resolve(file)));
        var steps = (List<Map<String, Object>>) fixture.get("steps");
        var matcher = new FixtureMatcher();
        var harness = new ClientHarness();

        for (int index = 0; index < steps.size(); index++) {
            var step = steps.get(index);
            try {
                run(step, harness, matcher);
            } catch (AssertionError | RuntimeException e) {
                var console = harness.page != null ? String.join("\n  ", harness.page.console) : "";
                throw new AssertionError("step " + (index + 1) + " " + JsonParser.stringify(step) + ": "
                        + e.getMessage() + "\nconsole:\n  " + console, e);
            }
        }
    }

    private static ClientLocale localeOf(Map<?, ?> told) {
        return new ClientLocale((String) told.get("language"), (String) told.get("timeZone"));
    }

    @SuppressWarnings("unchecked")
    private static void run(Map<String, Object> step, ClientHarness harness, FixtureMatcher matcher) {
        if (step.get("start") instanceof Map<?, ?> start) {
            var kept = start.get("kept") instanceof Map<?, ?> k ? (Map<String, Map<String, String>>) k : Map.<String, Map<String, String>>of();
            // a page without Web Crypto (plain HTTP) loads the pure JS fallback, with the same parameters: its session
            // is secured as any other
            harness.locale = start.get("locale") instanceof Map<?, ?> told ? localeOf(told) : ClientLocale.UNKNOWN;
            harness.start((String) start.get("hash"), Boolean.TRUE.equals(start.get("keyPairFails")), kept);
        } else if (step.get("setLocale") instanceof Map<?, ?> told) {
            harness.locale = localeOf(told);
        } else if (step.containsKey("expectSent")) {
            var sent = harness.nextSent();
            if (sent == null) {
                throw new AssertionError("nothing was sent");
            }
            matcher.match(step.get("expectSent"), sent, "$");
        } else if (step.containsKey("expectNothingSent")) {
            var sent = harness.sentWithin(500);
            if (!sent.isEmpty()) {
                throw new AssertionError("expected nothing sent, got " + JsonParser.stringify(sent));
            }
        } else if (step.get("receive") instanceof Map<?, ?> receive) {
            harness.receive((Map<String, Object>) matcher.substitute(receive));
        } else if (step.get("expectKept") instanceof Map<?, ?> kept) {
            harness.page.runUntilIdle();
            kept.forEach((scope, entries) -> matcher.match(entries, harness.storeOf((String) scope).all(), "$." + scope));
        } else if (step.get("setField") instanceof Map<?, ?> field) {
            harness.client.setFormField((String) matcher.substitute(field.get("vsid")), (String) field.get("name"),
                    matcher.substitute(field.get("value")));
        } else if (step.get("chooseFiles") instanceof Map<?, ?> choose) {
            // the user chooses files: the page keeps them and the event's form data tells the host what they are
            var files = new ArrayList<ClientFile>();
            for (var file : (List<?>) choose.get("files")) {
                var given = (Map<?, ?>) file;
                var fake = harness.page.new FakeFile((String) given.get("name"),
                        given.get("type") instanceof String type ? type : "",
                        Base64.getDecoder()
                                .decode((String) given.get("base64")));
                fake.held = Boolean.TRUE.equals(given.get("held"));
                harness.page.holdingFiles |= fake.held;
                files.add(fake);
            }
            var chosen = harness.client.chooseFiles(files);
            if (choose.containsKey("expectChosen")) {
                matcher.match(choose.get("expectChosen"), chosen, "$.chosen");
            }
            harness.client.setFormField((String) matcher.substitute(choose.get("vsid")), (String) choose.get("name"),
                    chosen);
        } else if (Boolean.TRUE.equals(step.get("releaseFiles"))) {
            harness.page.releaseFiles();
            harness.page.runUntilIdle();
        } else if (step.get("fire") instanceof Map<?, ?> fire) {
            harness.client.submit((String) matcher.substitute(fire.get("vsid")), ((Number) fire.get("event")).intValue());
            harness.page.runUntilIdle();
        } else if (step.get("expectScope") instanceof Map<?, ?> expect) {
            var vsid = (String) matcher.substitute(expect.get("vsid"));
            var scope = harness.scopeOf(vsid);
            if (scope == null) {
                throw new AssertionError("no view " + vsid);
            }
            matcher.match(expect.get("scope"), scope, "$[" + vsid + "]");
        } else if (step.containsKey("mount")) {
            harness.client.viewGarbageCollector.mount((String) matcher.substitute(step.get("mount")));
        } else if (step.containsKey("unmount")) {
            harness.client.viewGarbageCollector.unmount((String) matcher.substitute(step.get("unmount")));
        } else if (step.containsKey("expectNoView")) {
            var vsid = (String) matcher.substitute(step.get("expectNoView"));
            assertFalse("the view " + vsid + " is still there", harness.client.viewMap.containsKey(vsid));
        } else if (step.get("closeSocket") instanceof Number code) {
            harness.closeSocket(code.intValue());
        } else if (step.containsKey("socketError")) {
            harness.socketError();
        } else if (step.containsKey("expectNoReconnect")) {
            harness.expectNoReconnect();
        } else if (step.containsKey("expectReconnect")) {
            harness.awaitReconnect();
        } else if (step.get("expectAddress") instanceof Map<?, ?> address) {
            harness.page.runUntilIdle();
            if (!address.get("hash").equals(harness.address())) {
                throw new AssertionError("expected address " + address.get("hash") + ", was " + harness.address());
            }
            int entries = ((Number) address.get("entries")).intValue();
            if (harness.entriesAdded() != entries) {
                throw new AssertionError("expected " + entries + " entries added, were " + harness.entriesAdded());
            }
            if (address.get("at") instanceof Number at && harness.historyAt() != at.intValue()) {
                throw new AssertionError("expected the tab at " + at + ", was at " + harness.historyAt());
            }
        } else if (step.containsKey("back")) {
            harness.back();
        } else if (step.get("expectReload") instanceof Boolean reload) {
            if (harness.tab.reloaded != reload) {
                throw new AssertionError("expected reload = " + reload);
            }
        } else if (step.get("expectOutdated") instanceof Boolean outdated) {
            if (harness.client.isOutdated() != outdated) {
                throw new AssertionError("expected outdated = " + outdated);
            }
        } else {
            throw new AssertionError("unknown step");
        }
    }
}
