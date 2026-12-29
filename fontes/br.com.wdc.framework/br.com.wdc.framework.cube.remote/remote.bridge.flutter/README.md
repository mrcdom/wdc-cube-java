# remote.bridge.flutter

Flutter/Dart bridge for the **Remote Cube MVP** Host/Shell protocol. Implements the client (shell) side of the protocol in Dart — connects to `remote.host` over WebSocket, agrees on a key of its own for each connection (the handshake of protocol version 3), keeps the scopes — the view state each presenter publishes for its view, serialized as a JSON map — and provides base classes for Flutter widgets to render them and emit events.

It is the Flutter counterpart of the React (`remote.bridge.react`), TeaVM (`remote.bridge.teavm`) and Java (`remote.bridge.java`) bridges. Consumed by `flutter_commons` (and indirectly by all Flutter shells).

## Structure

```
lib/
  remote_bridge_flutter.dart        # Public entrypoint — exports the whole API
  src/
    bridge/
      ScopeCoordinator              # Central orchestrator: view registry, WS lifecycle,
                                    # submit, history, security, form data
      ViewBinding                     # Holder of a view's scope (JSON map from the server;
                                    # a patch, "~": true, is merged into it);
                                    # notifies the widget via forceUpdate()
      ClientStorage                 # Client storage contract (session / persistent, with a secure view)
      PageHistory                   # The browser's history of the page (the web shell implements it
                                    # over window.history, keeping in each new entry's state the
                                    # addresses before it (`trail`, the last 32), for a `uriReplace`
                                    # that steps back; none on desktop and mobile)
      ChannelCrypto                 # Primitives of protocol version 3: P-256 keys (SPKI), ECDH,
                                    # HKDF-SHA256, AES-256-GCM values (Base64(IV ‖ ciphertext ‖ tag))
      DataSecurity                  # The current connection's key: begin/complete handshake, cipher
      FlushRequestContext           # Handshake on every connection, then the queue of requests
                                    # (each sent again until the host says it ran it) and the
                                    # keep-alives; applies the host's messages, held while a
                                    # navigation's loads are pending
      ReconnectController           # Linear backoff for WebSocket reconnection: min(2000·n, 120000) ms
      ViewGarbageCollector          # Cleanup of ViewBindings of views removed by the host
      types.dart                    # Shared types (CoordinatorConfig, SecretValue, ...)
      constants.dart                # Protocol constants (fixed viewIds, timeouts, close codes)
    views/
      BaseView / BaseViewState      # Base StatefulWidget for bridge-driven views; binds to the
                                    # ViewBinding via vsid, rebuilds on a new scope; scope,
                                    # submit(eventId), setFormField(...), slot(vsid)
      SlotView                      # View that renders the child the server assigned to the slot
test/
  channel_crypto_test.dart          # Primitives: RFC 5869 HKDF vector, JDK interop vector, SPKI, GCM
  conformance_test.dart             # Runs every fixture of ../conformance/client/*.json over a fake
                                    # WebSocket and a fake browser history
  channel_lifecycle_test.dart       # Secret fields, reconnection with a new key, close 4002/4004/4001,
                                    # the hold of a pending navigation (its time limit, a drop),
                                    # the alert's OK once stopped, the address without a history
```

## Dependencies

| Package | Use |
|---------|-----|
| `web_socket_channel` ^3.0 | WebSocket communication with the host |
| `pointycastle` ^3.9 | ECDH P-256, HKDF-SHA256 and AES-256-GCM |

## Integration into a Flutter shell

Add it as a path dependency in the shell's `pubspec.yaml`:

```yaml
dependencies:
  remote_bridge_flutter:
    path: ../../../../../../br.com.wdc.framework/br.com.wdc.framework.cube.remote/remote.bridge.flutter
```

Initialize the bridge in `main.dart` (the shell gets the `appId` from `GET /api/session/init`; in the browser it keeps it in session storage, so an F5 reuses it) and register a factory per `CLASS_ID`:

```dart
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

final coordinator = ScopeCoordinator(
  CoordinatorConfig(
    appId: appId,
    baseWebSocketUrl: baseWsUrl,
    // the web shell only: what the bridge keeps in the tab, and the browser's history
    tabStorage: tabStorage,
    history: windowHistory,
  ),
);
coordinator.registerView(LoginView.viewId, (vsid, _) => LoginView(key: ValueKey(vsid), vsid: vsid));

// A view: reads its scope from the server and fires events by code
class LoginView extends BaseView {
  const LoginView({super.key, required super.vsid});

  static const viewId = 'c677cda52d14';

  @override
  State<LoginView> createState() => _LoginViewState();
}

class _LoginViewState extends BaseViewState<LoginView> {
  @override
  Widget build(BuildContext context) {
    // a field as the scope serializes it: a value, a list, or an object such as a {"code", "message"} error
    final error = scope['error'];
    // ...
  }

  void _emitLogin() {
    setFormField('p.userName', userName);
    setSecretFormField('p.password', password); // ciphered when the request goes out
    submit(1); // false while the connection is down: the event is refused (ADR 0121)
  }
}
```

This is the bridge's own surface. An application does not name codes or form data: it reads its scope through the state and sends through the emitter the view contract generates (`LoginState(scope)`, `LoginEmitter(this).onEnter(userName, password)`), and a form field's writer goes through `setField(name, value)`, which keeps the value in the form data and in the view's state of the scope.

## Requests

The wire is remote protocol 3, specified by [conformance/README.md](../conformance/README.md) and its fixtures. Requests are numbered from 0 with the page (nothing of the count is kept across a reload) and each one stays queued until the host says it ran it: every message carries a `requestId`, the host's answers say the last one run, and a new connection sends again, after its handshake, what had no answer. The keep-alive is a request of its own, the browser view's event `2`. A page is new (`newPage: true`, `requestId: -1` in the handshake) until the host answers one of its handshakes.

## Pending loads

A navigation whose loads are still on their way comes in a message with `uri` and `"pending": true`. The bridge holds it, with every message after it, until one comes without `"pending": true`, or `pendingHold` (1000 ms) passes; then it applies them all, in order, before the next frame: the user keeps seeing the screen they were on, then sees the new one with its data. Everything in a held message waits — scopes, `uri`, storage, released views (the "submitting" state stays meanwhile); only the requests it answers leave the queue at once, so that none goes again. A message with `"pending": true` and no `uri` is applied at once. When the connection ends, what is held is applied then, with the key of the connection it came on: the host counts it as delivered — its storage must not be lost.

## The address and the history

The host's `uri` is the client's `path`, which the next handshake carries (a host that lost the session makes it again there). Where there is a browser history (`CoordinatorConfig.history`, the web shell's), the bridge shows it: the page's first address and the answer to a Back or Forward take the place of the browser's entry, any other address is a new entry, and the address the page is at already adds none; while a Back waits for its answer, an address that answers an earlier request (the handshake's answer) changes nothing. On desktop and mobile there is no history: `onUriChanged` hears each address (the shells keep the last one).

## Files

A view hands the files the user chose to the bridge as `ClientFile`s (`BytesClientFile(name, type, bytes)`, or one of its own that reads on demand), through its emitter's sender or `chooseFiles(files)`; the event's form data says what they are. When the host asks for one (`"fileRequests"`), the coordinator answers at once in binary frames of 32 KiB on the same socket, and forgets a file once it sent it whole. A download in a scope is fetched at `downloadUrl(download)`, relative to the session's dispatcher address; the shell opens it (the Store's with `url_launcher`; ADR 0103).

## Security — protocol version 3

The normative specification is [docs/bridge-skeleton-protocol.md](../../../../docs/bridge-skeleton-protocol.md), §6; the JVM ends do the same in `ChannelCrypto.java` (`framework.commons`).

1. **Handshake on every connection** (the first one and each reconnection): the first message is `{"requestId": <last answered, or -1>, "newPage": ..., "path": ..., "appId": "<the session id>", "clientKey": "<Base64 SPKI of an ephemeral P-256 public key>", "protocol": 3}`. Nothing else goes out before the host answers `{"protocol": 3, "serverKey": "...", "requestId": ...}`. Right after the answer the first message goes: the requests that waited, or a keep-alive when none did, with the client storage, ciphered with the new key, and the client's `locale`: the platform's language and its offset from UTC (`-03:00`; Dart knows no IANA zone), or what `CoordinatorConfig.locale` reads. It goes again in the next message after either value changes. The handshake never carries the storage.
2. **Connection key**: `HKDF-SHA256(ikm = ECDH x-coordinate (32 bytes), salt = UTF-8 appId, info = "wdc-cube-remote/aes-256-gcm/v1", 32 bytes)`. A reconnection agrees on a new one; nothing long-lived is kept.
3. **Ciphered values** (storage values both ways, `p.password`): AES-256-GCM, 128-bit tag, a random 12-byte IV per value, on the wire as `Base64(IV ‖ ciphertext ‖ tag)`. A form field set with `setSecretFormField` holds a `SecretValue` and is ciphered when its request goes out, so it never travels in plaintext and always under the key of the connection that carries it. A storage value that does not authenticate is refused.
4. **Refusal**: `{"error": "unsupported-protocol", "protocols": [...]}` and/or close `4002`, or close `4004` (another tab, window or app instance took the session over) → the coordinator stops: it sends nothing more, does not reconnect, sets `isOutdated`, puts the browser's alert on its scope (`alertMessage: {"id": -1, "args": [<text>]}`, the text `outdatedText` or `takenOverText`, which the application may give in the user's language) and calls `onOutdated`; the alert's OK calls `onReload`. Close `4001` (an `appId` the host does not accept, or a rejected key) calls `onSessionInvalid`, where the shell forgets the id and reloads; refused again before a handshake was answered (`CoordinatorConfig.tabStorage` keeps that across the reload), the coordinator stops instead. Any other close (a drop, `4003` host full, `1011` session not made) reconnects, waiting longer at each attempt.
5. **Navigation signature**: the `sign` parameter of each address is the host's (HMAC-SHA256); the client only sends it back.

## Tests

```bash
flutter test
```

`CoordinatorConfig.connectChannel` replaces `WebSocketChannel.connect`, which is how the tests drive the client over a fake channel.
