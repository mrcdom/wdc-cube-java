import 'dart:async';
import 'dart:convert';
import 'dart:math';

import 'package:web_socket_channel/web_socket_channel.dart';

import 'client_storage.dart';
import 'constants.dart';
import 'data_security.dart';
import 'types.dart';
import 'scope_coordinator.dart';

/// Manages the WebSocket connection and request queue (remote protocol 2,
/// `conformance/README.md`).
///
/// Responsible for: the handshake that opens every connection, the queue of
/// requests (numbered from 0 with the page, each sent again on a new
/// connection until the host says it ran it), keep-alives, processing the
/// host's messages, and tracking the "submitting" state.
///
/// On each connection the first message is the handshake
/// `{"requestId", "newPage", "path", "clientKey", "appId", "protocol": 3}`;
/// nothing else goes out before the host answers it with its `serverKey`.
/// Right after the answer the first message goes: the requests that waited,
/// or a keep-alive when none did, with what the client keeps (`storage`).
class FlushRequestContext {
  final ScopeCoordinator app;

  WebSocketChannel? _channel;
  bool _isOpen = false;
  bool _isConnecting = false;

  /// Whether the connection's key is agreed (the host answered the handshake).
  bool _isReady = false;

  /// Whether the host answered a handshake of this page, on any of its
  /// connections. Until then none of the page's requests went out: the
  /// handshake says the page is new (`newPage`). After it, the page is not new,
  /// even with no request answered: the ones that went on a connection that
  /// dropped may have run, and the host answers with the last one that did.
  bool _pageAnswered = false;

  /// Whether the first message after the handshake, which carries what the
  /// client keeps (`storage`), is still to go out.
  bool _storageDue = false;

  /// The language and time zone the last message told on this connection;
  /// `null` before the first.
  ClientLocale? _localeSent;
  final Map<int, FormMapType> _requestMap = {};
  int _lastSentRequestId = -1;
  int _requestCount = 0;
  int _lastProcessedId = -1;

  /// The request of the last Back or Forward whose answer has not been drawn;
  /// `null` when none waits.
  int? _historyRequestId;

  /// Whether the page is not connected: from the moment its socket drops
  /// until a handshake is answered. Meanwhile the page takes no event of its
  /// views (see `ScopeCoordinator.submit`). A page that never connected yet
  /// is not down: its start waits for the first connection.
  bool down = false;
  Timer? _keepAliveTimer;
  Timer? _pendingKeepAliveTimer;
  Timer? _submittingTimer;
  Timer? _submittingTimeout;
  final Set<int> _userRequestIds = {};

  /// The step of the user's each message belongs to: `true` when it ends the
  /// step (it answers the user's first request still open), `false` when it
  /// comes during it (an action's progress). A message outside a step has none.
  final Expando<bool> _stepEnds = Expando<bool>();

  /// Whether the step of the user's that runs already made its entry in the
  /// browser's history: its later addresses take that entry's place.
  bool _stepAddressShown = false;

  /// The messages held since one that followed a step of the user's and said
  /// more is coming (`"pending": true` with a `uri`), in the order they came;
  /// `null` when nothing is held.
  List<Map<String, dynamic>>? _held;

  /// Ends the hold when the message that says the loads are answered does
  /// not come in time.
  Timer? _holdTimer;

  FlushRequestContext(this.app);

  void submit(
    FormMapType formMap,
    String vsid,
    int eventId, {
    bool silent = false,
  }) {
    _cancelPendingKeepAlive();

    final requestId = _requestCount++;
    formMap['requestId'] = requestId;
    final events = formMap['event'] as List<String>?;
    if (events != null) {
      events.add('$vsid:$eventId');
    } else {
      formMap['event'] = <String>['$vsid:$eventId'];
    }
    _requestMap[requestId] = formMap;

    if (!silent) {
      _userRequestIds.add(requestId);
    }

    _resetKeepAliveTimer();
    flush();
  }

  /// The page starts over, on a new session id: its requests are numbered
  /// from 0 again, and its next handshake says it is new.
  void newPage() {
    _requestMap.clear();
    _userRequestIds.clear();
    _stepAddressShown = false;
    _requestCount = 0;
    _lastSentRequestId = -1;
    _lastProcessedId = -1;
    _pageAnswered = false;
    _historyRequestId = null;
    down = false;
  }

  /// The request just submitted is a Back or Forward of the browser's: its
  /// answer gives the entry the browser is at.
  void historyRequested() {
    _historyRequestId = _requestCount - 1;
  }

  void flush() {
    if (!_isReady || app.isOutdated) return;

    // The first message after the handshake goes even with nothing queued: it
    // brings what the client keeps.
    if (_storageDue && _lastSentRequestId + 1 >= _requestCount) {
      app.submitKeepAlive();
      return;
    }

    final requestObj = <String, dynamic>{'event': <String>[]};
    var hasData = false;

    for (var i = _lastSentRequestId + 1; i < _requestCount; i++) {
      final requestItemObj = _requestMap[i];
      if (requestItemObj == null) continue;

      for (final entry in requestItemObj.entries) {
        final key = entry.key;
        final value = entry.value;
        if (value != null) {
          if (key == 'event') {
            (requestObj['event'] as List<String>).addAll(value as List<String>);
          } else if (value is Map) {
            final formData =
                requestObj.putIfAbsent(key, () => <String, dynamic>{})
                    as Map<String, dynamic>;
            for (final field in value.entries) {
              final fieldValue = field.value;
              formData[field.key as String] = fieldValue is SecretValue
                  ? app.dataSecurity.b64Cipher(fieldValue.text)
                  : fieldValue;
            }
          }
        }
      }
      requestObj['requestId'] = i;
      _lastSentRequestId = i;
      hasData = true;
    }

    if (!hasData) return;
    if (_storageDue) {
      _storageDue = false;
      _localeSent = null;
      // Every stored value, ciphered with this connection's key.
      final storage = _buildStorage();
      if (storage.isNotEmpty) {
        requestObj['storage'] = storage;
      }
    }
    _addLocale(requestObj);
    _channel?.sink.add(jsonEncode(requestObj));
    if (_userRequestIds.isNotEmpty) {
      _startSubmitting();
    }
  }

  /// Tells the host the client's language and time zone in the first message
  /// after the handshake, and again when either changed since; values the
  /// client does not know are left out, and so is the field.
  void _addLocale(Map<String, dynamic> requestObj) {
    ClientLocale told;
    try {
      told = app.locale();
    } catch (_) {
      told = ClientLocale.unknown;
    }
    final language = (told.language?.trim().isEmpty ?? true)
        ? null
        : told.language;
    final timeZone = (told.timeZone?.trim().isEmpty ?? true)
        ? null
        : told.timeZone;
    final now = ClientLocale(language: language, timeZone: timeZone);
    if (now == _localeSent) return;
    _localeSent = now;
    if (language != null || timeZone != null) {
      requestObj['locale'] = {
        if (language != null) 'language': language,
        if (timeZone != null) 'timeZone': timeZone,
      };
    }
  }

  void open(String url) {
    if (_isOpen || _isConnecting || app.isOutdated) return;
    _isConnecting = true;
    _isReady = false;
    _storageDue = false;
    app.dataSecurity.reset();

    final channel = app.connectChannel(Uri.parse(url), const ['wdc']);
    _channel = channel;

    channel.ready
        .then((_) {
          if (!identical(_channel, channel)) return;
          _isConnecting = false;
          final String clientKey;
          try {
            clientKey = app.dataSecurity.beginHandshake();
          } catch (error) {
            // No key pair, and none on a new try: the client stops.
            _dropChannel();
            channel.sink.close();
            app.markInsecure();
            return;
          }
          _isOpen = true;
          // The handshake: the only message until the host answers it.
          channel.sink.add(
            jsonEncode({
              'requestId': _lastProcessedId,
              'newPage': !_pageAnswered,
              'path': app.path,
              'clientKey': clientKey,
              'appId': app.id,
              'protocol': DataSecurity.protocol,
            }),
          );
        })
        .catchError((Object error) {
          if (!identical(_channel, channel)) return;
          _isConnecting = false;
          _handleDisconnect();
        });

    channel.stream.listen(
      (dynamic message) {
        if (!identical(_channel, channel)) return;
        if (_isReady) {
          _onMessage(message as String);
        } else {
          _onHandshakeAnswer(channel, message as String);
        }
      },
      onError: (Object error) {
        if (!identical(_channel, channel)) return;
        _handleDisconnect();
      },
      onDone: () {
        if (!identical(_channel, channel)) return;
        final closeCode = channel.closeCode;
        if (closeCode == closeReloadRequired) {
          // The host does not accept the session id: a new page, or a stop
          _dropChannel();
          app.sessionInvalid();
          return;
        }
        if (closeCode == closeUnsupportedProtocol) {
          _refusedProtocol();
          return;
        }
        if (closeCode == closeSessionReplaced) {
          _dropChannel();
          app.markTakenOver();
          return;
        }
        // A drop, a full host (4003), a session not made (1011): connect again
        _handleDisconnect();
      },
    );
  }

  /// The host's answer to the handshake: its key, or the refusal of this
  /// client's protocol version.
  void _onHandshakeAnswer(WebSocketChannel channel, String rawMessage) {
    final answer = jsonDecode(rawMessage) as Map<String, dynamic>;
    final serverKey = answer['serverKey'];
    if (answer['error'] == 'unsupported-protocol') {
      _refusedProtocol();
      return;
    }
    // The first message on the socket answers the hello: one that is no such
    // answer (no key, another version, no request id) comes from no host this
    // client can talk to, and the socket goes.
    final answered = answer['requestId'];
    if (answer['protocol'] != DataSecurity.protocol ||
        serverKey is! String ||
        answered is! int) {
      _handleDisconnect();
      channel.sink.close();
      return;
    }
    try {
      app.dataSecurity.completeHandshake(serverKey, app.id);
    } on ArgumentError {
      _handleDisconnect();
      channel.sink.close();
      return;
    }

    _isReady = true;
    _pageAnswered = true;
    down = false;
    app.isConnected = true;
    app.reconnectController.connected();
    app.sessionAccepted();

    // The last request the host ran: the ones after it go again. One above
    // every request of this page (the host ran another page's, under this
    // session id) numbers the next one after it.
    _acknowledge(answered);
    if (answered >= _requestCount) {
      _requestCount = answered + 1;
    }
    _lastSentRequestId = _lastProcessedId;
    _storageDue = true;
    _initKeepAliveChecks();
    _receive(answer);
  }

  /// The host does not speak this client's protocol version: the app is out
  /// of date and does not reconnect.
  void _refusedProtocol() {
    final channel = _channel;
    _dropChannel();
    channel?.sink.close();
    app.markOutdated();
  }

  /// Forgets the channel without reconnecting.
  void _dropChannel() {
    _isOpen = false;
    _isConnecting = false;
    _isReady = false;
    _storageDue = false;
    _channel = null;
    app.isConnected = false;
    _releaseHeld();
    app.dataSecurity.reset();
    _stopKeepAliveChecks();
    _cancelPendingKeepAlive();
    _userRequestIds.clear();
    _stepAddressShown = false;
    _stopSubmitting();
  }

  void close() {
    _isOpen = false;
    _isConnecting = false;
    _isReady = false;
    _storageDue = false;
    _releaseHeld();
    app.dataSecurity.reset();
    _stopKeepAliveChecks();
    _cancelPendingKeepAlive();
    _stopSubmitting();
    // Forgotten before closing: the close callback that follows sees no current channel, and does not reconnect
    final channel = _channel;
    _channel = null;
    channel?.sink.close();
  }

  void _handleDisconnect() {
    if (_channel == null) return; // Intentional close — don't reconnect
    // A page a handshake answered is down, and what its views set for an
    // event that has not gone is dropped; a page never answered is not down:
    // its start waits for the first connection.
    if (_pageAnswered) {
      down = true;
      app.dropForm();
    }
    _isOpen = false;
    _isConnecting = false;
    _isReady = false;
    _storageDue = false;
    _channel = null;
    // What is held came on this connection, which the host counts as
    // delivered: it is applied, with its key — its storage included (a
    // reattached session then sends every scope whole).
    _releaseHeld();
    app.dataSecurity.reset();
    app.isConnected = false;
    _stopKeepAliveChecks();
    _cancelPendingKeepAlive();
    // What was sent and not answered stays queued: it goes again after the
    // next handshake, less what its answer says the host already ran.
    _userRequestIds.clear();
    // The step that ran ends here: its requests go again, and their answers
    // make no step of their own.
    _stepAddressShown = false;
    _stopSubmitting();
    if (!app.isOutdated) {
      app.reconnectController.reconnect();
    }
  }

  void _onMessage(String rawMessage) {
    final response = jsonDecode(rawMessage) as Map<String, dynamic>;
    if (response['error'] == 'unsupported-protocol') {
      _refusedProtocol();
      return;
    }

    // The connection is back once the host answers past the handshake.
    if (app.reconnectController.count > 0) {
      app.reconnectController.reset();
    }

    final answered = response['requestId'];
    if (answered is int) {
      if (_userRequestIds.isNotEmpty) {
        _stepEnds[response] = _userRequestIds.reduce(min) <= answered;
      }
      _acknowledge(answered);
    }
    final requests = response['fileRequests'];
    if (requests is List && requests.isNotEmpty) {
      // the presenter waits for these, and its answer for it: they go now,
      // also while the message is held
      final channel = _channel;
      app.clientFiles.answer(requests, (frame) {
        if (channel == null || !identical(_channel, channel)) return false;
        channel.sink.add(frame);
        return true;
      });
    }
    _receive(response);
  }

  /// The host ran the requests up to [answered]: they leave the queue.
  void _acknowledge(int answered) {
    if (answered <= _lastProcessedId) return;
    _requestMap.removeWhere((id, _) => id <= answered);
    _userRequestIds.removeWhere((id) => id <= answered);
    _lastProcessedId = answered;
    if (_lastSentRequestId < answered) {
      _lastSentRequestId = answered;
    }
  }

  /// Applies [response], or holds it: a message that follows a step of the
  /// user's (it carries `uri`) and says more is coming is held, with the ones
  /// after it, until one does not say so or [pendingHold] passes.
  void _receive(Map<String, dynamic> response) {
    final held = _held;
    if (held != null) {
      held.add(response);
      if (response['pending'] != true) {
        _releaseHeld();
      }
    } else if (response['uri'] != null && response['pending'] == true) {
      // The screen the user is on stays until the loads are answered.
      _held = [response];
      _holdTimer = Timer(pendingHold, _releaseHeld);
    } else {
      _applyMessage(response);
    }

    flush();
    _updateSubmitting();
  }

  /// Applies the messages held, in order, all of them before the next frame.
  void _releaseHeld() {
    final held = _held;
    if (held == null) return;
    _held = null;
    _holdTimer?.cancel();
    _holdTimer = null;
    for (final response in held) {
      _applyMessage(response);
    }
    _updateSubmitting();
  }

  void _applyMessage(Map<String, dynamic> response) {
    final step = _stepEnds[response];
    final uri = response['uri'];
    if (uri is String) {
      // While a Back or Forward waits for its answer, the browser is at the
      // entry the user went to: an address from before that answer (the one
      // the answer to a handshake brings) changes nothing.
      final back = _historyRequestId;
      final requestId = response['requestId'];
      if (back == null || (requestId is int && requestId >= back)) {
        // The page's first address, and the answer to a Back, take the place
        // of the browser's entry; so does every address of a step after the
        // one that made its entry (an action's progress, and then its
        // answer): one entry per step; and so does an address the host marks
        // (`uriReplace`), and the entries before it of the places it names
        // (`uriReplaceUnder`), which may step back instead onto the entry it
        // equals.
        final under = response['uriReplaceUnder'];
        final asked = response['uriReplace'] == true && back == null
            ? <String>{if (under is List) ...under.whereType<String>()}
            : null;
        // So does the host's address after a Back or Forward made while the
        // page was not connected, which the host never saw.
        final replace =
            asked != null ||
            back != null ||
            app.firstAddressDue ||
            app.addressMovedWhileDown ||
            (step != null && _stepAddressShown);
        if (app.showAddress(uri, replace: replace, asked: asked) &&
            step != null) {
          _stepAddressShown = true;
        }
        app.firstAddressDue = false;
        app.addressMovedWhileDown = false;
        _historyRequestId = null;
      }
    }
    if (step == true) {
      _stepAddressShown = false;
    }

    if (response['storage'] != null) {
      app.applyStorageDelta(response['storage'] as Map<String, dynamic>);
    }

    if (response['scopes'] != null) {
      app.applyScopes(response['scopes'] as List<dynamic>);
    }

    // After the scopes that let go of them.
    if (response['releasedViews'] != null) {
      app.viewGarbageCollector.released(
        response['releasedViews'] as List<dynamic>,
      );
    }
    if (response['activeViews'] != null) {
      app.viewGarbageCollector.active(response['activeViews'] as List<dynamic>);
    }
  }

  // :: Keep-alive

  void _initKeepAliveChecks() {
    _stopKeepAliveChecks();
    _keepAliveTimer = Timer(keepAliveInterval, _keepAlive);
  }

  void _stopKeepAliveChecks() {
    _keepAliveTimer?.cancel();
    _keepAliveTimer = null;
  }

  void _keepAliveNow() {
    _cancelPendingKeepAlive();
    if (_isReady) {
      _pendingKeepAliveTimer = Timer(const Duration(milliseconds: 80), () {
        _pendingKeepAliveTimer = null;
        if (_isReady) {
          app.submitKeepAlive();
        }
      });
    }
  }

  void _cancelPendingKeepAlive() {
    _pendingKeepAliveTimer?.cancel();
    _pendingKeepAliveTimer = null;
  }

  void _resetKeepAliveTimer() {
    if (_keepAliveTimer != null) {
      _stopKeepAliveChecks();
      _keepAliveTimer = Timer(keepAliveInterval, _keepAlive);
    }
  }

  void _keepAlive() {
    _stopKeepAliveChecks();
    _keepAliveNow();
    _keepAliveTimer = Timer(keepAliveInterval, _keepAlive);
  }

  // :: Submitting state

  /// The page is busy while a request of the user's waits for its answer, and
  /// while a screen whose data is still coming is held.
  void _updateSubmitting() {
    if (_userRequestIds.isNotEmpty || _held != null) {
      _startSubmitting();
    } else {
      _stopSubmitting();
    }
  }

  void _startSubmitting() {
    _submittingTimer ??= Timer(const Duration(milliseconds: 200), () {
      _submittingTimer = null;
      _applySubmitting(true);
    });
    _submittingTimeout ??= Timer(const Duration(seconds: 5), () {
      _submittingTimeout = null;
      _stopSubmitting();
    });
  }

  void _stopSubmitting() {
    _submittingTimer?.cancel();
    _submittingTimer = null;
    _submittingTimeout?.cancel();
    _submittingTimeout = null;
    _applySubmitting(false);
  }

  void _applySubmitting(bool value) {
    final scope = app.viewMap[browserVsid];
    if (scope != null && scope.values['submitting'] != value) {
      scope.patchField('submitting', value);
    }
  }

  // :: Storage helpers

  /// What the client keeps, for the first message after a handshake: each
  /// scope's entries, ciphered with the connection key; a scope with nothing
  /// kept is left out.
  Map<String, dynamic> _buildStorage() {
    final result = <String, dynamic>{};

    void addScope(String scopeName, ClientStorage storage) {
      final all = storage.all;
      if (all.isNotEmpty) {
        result[scopeName] = {
          for (final e in all.entries)
            e.key: app.dataSecurity.b64Cipher(e.value),
        };
      }
    }

    addScope('session', app.sessionStorage);
    addScope('persistent', app.persistentStorage);
    addScope('persistent-secure', app.persistentStorage.secure);
    return result;
  }
}
