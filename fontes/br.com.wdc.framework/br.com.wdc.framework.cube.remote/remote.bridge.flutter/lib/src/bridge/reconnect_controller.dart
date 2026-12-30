import 'dart:async';

import 'constants.dart';
import 'scope_coordinator.dart';

/// Manages exponential-backoff reconnection to the WebSocket server. The count
/// of attempts goes back to zero only once the host answers a message after
/// the handshake ([reset]): a socket that opens, or a handshake answered, does
/// not prove the session works, and a session the host cannot make closes
/// right after them (1011), to be tried again later.
class ReconnectController {
  final ScopeCoordinator app;
  late String url;
  int count = 0;
  Timer? _reconnectTimer;
  int delay = 0;

  ReconnectController(this.app) {
    url = socketUrl(app.baseWebSocketUrl, app.id);
  }

  /// The session's WebSocket address: it carries only the id's route, which
  /// opens nothing; the handshake proves the session with the whole id.
  static String socketUrl(String baseWebSocketUrl, String sessionId) =>
      '$baseWebSocketUrl/dispatcher/${routeOf(sessionId)}';

  /// The route of a session id: its part before the dot, which a socket's
  /// path and a download's address carry.
  static String routeOf(String sessionId) {
    final dot = sessionId.indexOf('.');
    return dot < 0 ? sessionId : sessionId.substring(0, dot);
  }

  void close() {
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
  }

  /// The socket dropped: one more failed attempt, shown on the browser's
  /// scope as data (`numAttempt`, `delay`), and the countdown starts.
  void reconnect() {
    count++;
    delay = (2000 * count).clamp(0, 120000);

    _updateBrowserError();

    _reconnectTimer ??= Timer.periodic(
      const Duration(seconds: 1),
      (_) => check(),
    );
  }

  void check() {
    if (app.viewMap[browserVsid] == null) {
      reset();
      return;
    }
    if (app.isConnected) {
      pause();
      return;
    }

    if (delay > 0) {
      delay -= 1000;
      if (delay < 0) delay = 0;
    }

    _updateBrowserError();

    if (delay <= 0) {
      Future.microtask(() => app.assureContextExchangerIsConnected());
    }
  }

  /// A connection is open: the countdown stops, but the count stays, so a
  /// session the host closes again right away is tried again after a longer
  /// wait. The attempt stays on the browser's scope, with no time left, until
  /// the handshake is answered ([connected]): until then the page takes no
  /// event, and shows it.
  void pause() {
    delay = 0;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    final browserView = app.viewMap[browserVsid];
    final error = browserView?['error'];
    if (error is Map && error['delay'] is num && error['delay'] != 0) {
      browserView!.patchField('error', {'numAttempt': count, 'delay': 0});
    }
  }

  /// A handshake was answered: the page takes events again, and the attempt
  /// goes. The count stays.
  void connected() {
    app.viewMap[browserVsid]?.removeField('error');
  }

  /// The host answered on this connection: the session works, and the count
  /// of attempts starts over.
  void reset() {
    final browserView = app.viewMap[browserVsid];
    if (browserView != null) {
      browserView.removeField('error');
    }

    count = 0;
    delay = 0;

    _reconnectTimer?.cancel();
    _reconnectTimer = null;
  }

  void checkNow() {
    delay = 0;
    check();
  }

  void _updateBrowserError() {
    final bvScope = app.viewMap[browserVsid];
    if (bvScope == null) return;
    bvScope.patchField('error', {'numAttempt': count, 'delay': delay});
  }
}
