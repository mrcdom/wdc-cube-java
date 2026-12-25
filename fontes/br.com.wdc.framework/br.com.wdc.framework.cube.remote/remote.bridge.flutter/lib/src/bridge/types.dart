import 'package:pointycastle/export.dart';
import 'package:web_socket_channel/web_socket_channel.dart';

import 'client_storage.dart';
import 'page_history.dart';

/// Factory that creates a widget given its vsid and optional props.
typedef ViewFactory = Object Function(String vsid, Map<String, dynamic> props);

/// Form data map: { vsid -> { fieldName -> value } } + event + requestId.
typedef FormMapType = Map<String, dynamic>;

/// Opens the WebSocket channel to [uri] with the given [protocols].
typedef ChannelConnector =
    WebSocketChannel Function(Uri uri, Iterable<String> protocols);

/// A form value that travels ciphered with the connection key (e.g.
/// `p.password`). It is ciphered when its request goes out, so it is never
/// sent in plaintext and always with the key of the connection that carries it.
class SecretValue {
  final String text;

  const SecretValue(this.text);

  @override
  String toString() => 'SecretValue(***)';
}

/// Makes the ephemeral key pair of a connection.
typedef KeyPairMaker = AsymmetricKeyPair<ECPublicKey, ECPrivateKey> Function();

/// Configuration needed to bootstrap the coordinator (platform provides these).
class CoordinatorConfig {
  final String appId;
  final String baseWebSocketUrl;

  /// Session-scoped storage (in-memory; lives while the app is running).
  final ClientStorage? sessionStorage;

  /// Persistent-scoped storage (backed by SharedPreferences / Keychain).
  final ClientStorage? persistentStorage;

  /// What the bridge keeps for itself while the tab lives, apart from the
  /// application's storage: it survives a reload of the page (on the web, the
  /// tab's `sessionStorage`, under keys of its own). In memory when absent.
  final ClientStorage? tabStorage;

  /// The browser's history of the page, where there is one (the web); `null`
  /// on desktop and mobile, where the address is the bridge's alone.
  final PageHistory? history;

  /// Opens the WebSocket channel; [WebSocketChannel.connect] when absent.
  final ChannelConnector? connectChannel;

  /// Makes the key pair of each connection; [ChannelCrypto.newKeyPair] when
  /// absent. A failure stops the client: it cannot speak protocol 2.
  final KeyPairMaker? newKeyPair;

  const CoordinatorConfig({
    required this.appId,
    required this.baseWebSocketUrl,
    this.sessionStorage,
    this.persistentStorage,
    this.tabStorage,
    this.history,
    this.connectChannel,
    this.newKeyPair,
  });
}
