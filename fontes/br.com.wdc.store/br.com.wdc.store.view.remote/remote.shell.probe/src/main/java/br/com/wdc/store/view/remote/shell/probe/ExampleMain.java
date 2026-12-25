package br.com.wdc.store.view.remote.shell.probe;

import java.io.PrintStream;
import java.util.Map;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;

/**
 * Demonstrates how to use {@link HostClient} to connect to a running Host, go to the address the host signed (as a
 * browser's history does) and print the scopes.
 *
 * <p>Run with a Host server running at {@code http://localhost:8080}.
 */
public class ExampleMain {
    
    static final PrintStream out = System.out; // NOSONAR
    static final PrintStream err = System.err; // NOSONAR

    public static void main(String[] args) throws Exception {
        String serverUrl = args.length > 0 ? args[0] : "http://localhost:8080";

        out.println("=== HostClient example — connecting to " + serverUrl + " ===");

        try (var client = HostClient.connect(serverUrl)) {

            // -- Step 1: connect() returns once the page's start is answered: the first screen is there --
            out.println("\n[1] The first screen, at " + client.uri());
            printScopes("Initial scopes", client);

            // -- Step 2: Go to the signed address the host sent (history, event -2) --
            String navigationUri = client.uri();
            if (navigationUri != null) {
                out.println("\n[2] Navigating to: " + navigationUri);
                HostResponse afterNav = client.navigate(navigationUri);
                out.println("    Response: " + afterNav);
                printScopes("After navigation", client);
            } else {
                out.println("\n[2] Skipping navigation — no URI available.");
            }

            // -- Step 3: Submit an event on the first available view (if any) --
            var allScopes = client.allScopes();
            if (!allScopes.isEmpty()) {
                ScopeSnapshot firstView = allScopes.iterator().next();
                out.println("\n[3] Submitting event 1 on: " + firstView.instanceId());
                long requestId = client.submit(firstView.instanceId(), 1, Map.of());
                try {
                    HostResponse afterEvent = client.awaitResponseFor(requestId);
                    out.println("    Response: " + afterEvent);
                    printScopes("After event", client);
                } catch (java.util.concurrent.TimeoutException e) {
                    out.println("    No response after event.");
                }
            } else {
                out.println("\n[3] No scopes available — skipping event submission.");
            }

            out.println("\n=== Done ===");
        }
    }

    private static void printScopes(String label, HostClient client) {
        var all = client.allScopes();
        out.println("    " + label + " (" + all.size() + " views):");
        all.forEach(vs -> {
            out.println("      [" + vs.instanceId() + "] " + vs.values());
        });
    }
}
