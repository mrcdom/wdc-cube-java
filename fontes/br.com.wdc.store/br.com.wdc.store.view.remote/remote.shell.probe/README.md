# remote.shell.probe

Java probe for running scenarios against the **remote.host** of the **WDC Store** application.

## Purpose

Runs programmatic scenarios against the host through the remote presentation protocol. It is used for:

- **Throughput benchmarks** — measures how many requests per second the host handles with multiple parallel sessions
- **Memory measurement** — quantifies memory consumption per active session
- **Behavioral validation** — verifies that complete flows (e.g. buying a product) work correctly through the protocol

It is not a rendering thin client — it shows no UI. It is an observability and testing tool for the protocol layer.

## Scenarios

| Class | Type | Description |
|--------|------|-----------|
| `ConcurrentThroughputScenario` | Benchmark | Fires N parallel sessions going around the store as users do (clicks and history back) and measures aggregate throughput and latency |
| `MemoryPerSessionScenario` | Benchmark | Opens K sessions and measures heap per session |
| `BuyProductScenario` | Behavioral | Complete flow: login → home → product → cart → receipt |
| `ScenarioAssert` | Utility | Assertions for validating scopes |

## Moving around the store

A scenario moves as a user does: it fires the actions the screens bind (`onOpenProduct`, `onOpenCart`, `onOpenProducts`, ...), and goes back in the history with `HostClient.navigate(uri)` (event `-2`), to an address the host sent (`HostClient.uri()`). The host signs its addresses and refuses one it did not sign, so a scenario cannot build an address of its own. `HostClient.start(uri)` (event `-1`) is a page load: the host draws every view again, whole; a scenario that used it for each step would measure page reloads.

## Dialogs

Removing a cart item, signing out and changing a price ask first: the root draws a confirmation over the page (`RootPresenterClient.dialogViewId()`), and the action happens only on its yes. A scenario finds it among the views the server sent, by its class id (`ConfirmPresenterClient.required(client).onYes()`), and closes an alert the same way (`AlertPresenterClient.required(client).onClose()`: the price changed, a purchase refused because the prices changed).

## Prerequisites

- **Java 25**
- **Maven 3.9+**
- Backend running (port 8080 by default)
- For the benchmarks, the backend without the per-address limits: every session comes from one address, past the default 50 live sessions and 60 inits a minute. Set `sessionsPerAddress = 0` and `sessionInitsPerMinute = 0` under `[server]` in `application.local.toml`.

## Running

```bash
# Concurrent throughput
mvn exec:java -Dexec.mainClass="br.com.wdc.store.view.remote.shell.probe.ConcurrentThroughputScenario"

# Memory per session
mvn exec:java -Dexec.mainClass="br.com.wdc.store.view.remote.shell.probe.MemoryPerSessionScenario"

# Basic example
mvn exec:java -Dexec.mainClass="br.com.wdc.store.view.remote.shell.probe.ExampleMain"
```

## Benchmark results

Results are in `src/docs/benchmarks/`:

- `concurrent-throughput-laptop.txt` — on a development laptop, with the backend, H2 and the client on the same machine (remote protocol 2, the scenario moving by clicks)
- `concurrent-throughput-server.txt` — on a production server, taken before the scenario moved by clicks: each step was a page start (event `-1`) to an address the host did not sign, so the host stayed on Home and drew every view again, whole. It measures page reloads of Home, not navigation, and is not comparable with what the scenario measures now.

## Dependencies

- `remote.bridge.java` (framework) — base for the WebSocket connection to the host
