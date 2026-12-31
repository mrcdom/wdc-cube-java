import 'dart:math';
import 'dart:ui' show PlatformDispatcher;

import 'package:flutter/widgets.dart';
import 'package:web_socket_channel/web_socket_channel.dart';

import 'client_files.dart';
import 'client_storage.dart';
import 'constants.dart';
import 'data_security.dart';
import 'flush_request_context.dart';
import 'page_history.dart';
import 'reconnect_controller.dart';
import 'types.dart';
import 'view_garbage_collector.dart';
import 'view_binding.dart';

/// Central orchestrator: view registry, form data, history, submit routing,
/// and WebSocket lifecycle (each connection agrees on its own key, see
/// [DataSecurity]).
class ScopeCoordinator {
  /// The active coordinator instance (set after construction).
  static late ScopeCoordinator instance;

  String _id;

  /// The session id (appId) the connections open on.
  String get id => _id;

  final String baseWebSocketUrl;

  final Map<String, ViewFactory> viewFactoryMap = {};
  final Map<String, ViewBinding> viewMap = {};

  FormMapType formMap = {};

  bool isConnected = false;

  /// Whether this client stopped: the host refused its protocol version, or
  /// another connection took the session over. Nothing more is sent, it does
  /// not reconnect, and the browser's alert (`alertMessage`) says why.
  bool isOutdated = false;

  /// The address the client is at: the host's last one, or the page's own
  /// when it starts.
  String path = '/';

  /// The browser's history of the page; `null` where there is none.
  final PageHistory? history;

  /// Whether the next address the host gives is the page's first: it takes
  /// the place of the browser's entry (the address the page was opened at)
  /// instead of adding one.
  bool firstAddressDue = true;

  /// Whether the browser's address changed while the page was not connected
  /// (a Back or Forward): the host was told nothing, and the next address it
  /// gives takes the place of the entry the browser is at, so the two agree
  /// again.
  bool addressMovedWhileDown = false;

  void Function() _unlistenHistory = _noopSync;

  final DataSecurity dataSecurity;

  /// The files the user chose, until the host reads them.
  final ClientFiles clientFiles = ClientFiles();
  late final FlushRequestContext contextExchanger;
  late final ReconnectController reconnectController;
  late final ViewGarbageCollector viewGarbageCollector;

  /// Called when the host does not accept the session id (close 4001): the
  /// shell forgets the id it kept and reloads the page (or, without one, asks
  /// the host for another id and starts again). A refusal again before the
  /// host answered a handshake stops the client instead ([isOutdated]).
  void Function() onSessionInvalid = () {};

  /// Called when the client stops ([isOutdated]): the host refused its
  /// protocol version, or another connection took the session over.
  void Function() onOutdated = _noopSync;

  /// Called with each address the host gives, once the client is at it.
  void Function(String uri) onUriChanged = _defaultOnUriChanged;

  /// Reloads the page: the alert's OK once the client stopped. `null` where
  /// the page cannot reload (the alert then has no OK).
  void Function()? onReload;

  /// What the user is told when the host does not speak this client's
  /// version: [outdatedMessage] (English) unless the application gives it in
  /// the user's language.
  String outdatedText = outdatedMessage;

  /// What the user is told when another connection took this page's session
  /// over (close 4004): [takenOverMessage] (English) unless the application
  /// gives it in the user's language.
  String takenOverText = takenOverMessage;

  /// What the user is told when this client cannot make the key pair of the
  /// connection: [insecureMessage] (English) unless the application gives it
  /// in the user's language.
  String insecureText = insecureMessage;

  /// The language and time zone the client tells the host, read before each
  /// message ([CoordinatorConfig.locale]).
  final LocaleReader locale;

  /// The platform's language, and its time zone as the offset from UTC now
  /// (Dart knows no IANA zone).
  static ClientLocale platformLocale() {
    final tag = PlatformDispatcher.instance.locale.toLanguageTag();
    final offset = DateTime.now().timeZoneOffset;
    final minutes = offset.inMinutes.abs();
    final sign = offset.isNegative ? '-' : '+';
    final hh = (minutes ~/ 60).toString().padLeft(2, '0');
    final mm = (minutes % 60).toString().padLeft(2, '0');
    return ClientLocale(
      language: tag == 'und' ? null : tag,
      timeZone: '$sign$hh:$mm',
    );
  }

  /// Session-scoped storage: lives while the app is running.
  late final ClientStorage sessionStorage;

  /// Persistent-scoped storage: survives app restarts, synced on bootstrap.
  late final ClientStorage persistentStorage;

  /// What the bridge keeps for itself while the tab lives (see
  /// [CoordinatorConfig.tabStorage]).
  late final ClientStorage tabStorage;

  /// The key of [tabStorage] that says the page reloaded because the host did
  /// not accept its session id, and no handshake was answered since.
  static const reloadedKey = 'reloaded';

  /// Opens the WebSocket channel.
  final ChannelConnector connectChannel;

  ScopeCoordinator(CoordinatorConfig config)
    : _id = config.appId,
      baseWebSocketUrl = config.baseWebSocketUrl,
      history = config.history,
      connectChannel = config.connectChannel ?? _connectWebSocket,
      locale = config.locale ?? platformLocale,
      dataSecurity = DataSecurity(config.newKeyPair) {
    instance = this;
    viewMap[browserVsid] = ViewBinding(browserVsid);

    sessionStorage = config.sessionStorage ?? InMemoryClientStorage();
    persistentStorage = config.persistentStorage ?? InMemoryClientStorage();
    tabStorage = config.tabStorage ?? InMemoryClientStorage();

    contextExchanger = FlushRequestContext(this);
    reconnectController = ReconnectController(this);
    viewGarbageCollector = ViewGarbageCollector(this);
  }

  /// Convenience factory that generates a random appId.
  factory ScopeCoordinator.withRandomId({required String baseWebSocketUrl}) {
    final appId = _makeUniqueId();
    return ScopeCoordinator(
      CoordinatorConfig(appId: appId, baseWebSocketUrl: baseWebSocketUrl),
    );
  }

  // :: View Registry

  void registerView(String viewId, ViewFactory factory) {
    viewFactoryMap[viewId] = factory;
  }

  Object? createView(String vsid, [Map<String, dynamic>? props]) {
    final parts = vsid.split(':');
    final factory = viewFactoryMap[parts[0]];
    if (factory == null) {
      throw StateError('No view registered for viewId: "${parts[0]}"');
    }

    viewMap.putIfAbsent(vsid, () => ViewBinding(vsid));
    return factory(vsid, props ?? {});
  }

  /// Creates a view widget, returning SizedBox.shrink() if the factory doesn't produce a Widget.
  Widget createViewWidget(String vsid, [Map<String, dynamic>? props]) {
    final obj = createView(vsid, props);
    return obj is Widget ? obj : const SizedBox.shrink();
  }

  // :: Connection

  void connect() {
    if (isOutdated) return;
    reconnectController.checkNow();
  }

  void assureContextExchangerIsConnected() {
    if (isOutdated) return;
    contextExchanger.open(reconnectController.url);
  }

  // :: Lifecycle

  /// Starts the page: connects, and asks the host for the address it is at
  /// (the browser's, where there is a history; [path] otherwise).
  void onStart() {
    final history = this.history;
    if (history != null) {
      final address = history.address;
      path = address.isNotEmpty ? address : '/';
      _unlistenHistory();
      _unlistenHistory = history.listen(_onHistoryPop);
    }
    firstAddressDue = true;
    assureContextExchangerIsConnected();
    // Straight into the form: a shell that starts while the page is down still
    // starts at its address.
    _formDataOf(browserVsid)['p.path'] = path;
    submit(browserVsid, browserStart);
  }

  void onStop() {
    _unlistenHistory();
    _unlistenHistory = _noopSync;
    contextExchanger.close();
    reconnectController.close();
  }

  /// The user went Back or Forward to [address]: the host is asked to go
  /// there, and its answer takes the place of that entry.
  /// Whether a step back the bridge took is on its way: the browser has not
  /// told yet that it came there.
  bool _stepping = false;

  /// The address the entry a step back lands on gets, once the browser tells
  /// it came there: the one the step was for, or the newest the host gave
  /// meanwhile; `null` when the entry has it already.
  String? _landing;

  void _onHistoryPop(String address) {
    if (_stepping) {
      // The page's own step back over the entries an address took the place
      // of: the newest address goes in the entry it came to, and the host,
      // which published it, is told nothing.
      final landing = _landing;
      _stepping = false;
      _landing = null;
      if (landing != null && landing != address) history?.replace(landing);
      return;
    }
    final target = address.isNotEmpty ? address : '/';
    if (target == path) return;
    if (contextExchanger.down) {
      // Not connected: the Back goes nowhere, and the host's address, once it
      // answers, takes the entry back.
      addressMovedWhileDown = true;
      return;
    }
    path = target;
    setFormField(browserVsid, 'p.path', target);
    submit(browserVsid, browserHistoryChanged);
    contextExchanger.historyRequested();
  }

  /// Shows [uri], the host's address, as the page's: the first one of the
  /// page and the answer to a Back or Forward ([replace]) take the place of
  /// the browser's entry, any other is a new entry, and the address the page
  /// is at already adds none. An address the host marks to replace the entry
  /// ([asked]: the places whose entries go too, `uriReplaceUnder`, none for
  /// the current entry alone) takes the place of the current entry and of the
  /// entries just before it of those places: it lands on the earliest of them,
  /// or goes back to the entry before them when it is that address, so the
  /// same destination is never two entries in a row; the Back that brings
  /// finds the page at its path, or writes the address in the entry it came to
  /// ([_landing]), and sends nothing. While that step is on its way, the
  /// newest address waits for it and takes the place of the entry it lands
  /// on: the page does not write in the entry it is leaving, and a second
  /// replace goes no further back than the first. Answers whether the
  /// browser's address changed.
  bool showAddress(String uri, {required bool replace, Set<String>? asked}) {
    path = uri;
    final history = this.history;
    var changed = false;
    if (history != null && _stepping) {
      _landing = uri;
      changed = true;
    } else if (history != null && history.address != uri) {
      if (asked != null) {
        final trail = history.trail;
        var under = 0;
        while (under < trail.length &&
            asked.contains(_placeOf(trail[trail.length - 1 - under]))) {
          under++;
        }
        if (under < trail.length && trail[trail.length - 1 - under] == uri) {
          _stepping = true;
          _landing = null;
          history.go(-(under + 1));
        } else if (under > 0) {
          _stepping = true;
          _landing = uri;
          history.go(-under);
        } else {
          history.replace(uri);
        }
      } else if (replace) {
        history.replace(uri);
      } else {
        history.push(uri);
      }
      changed = true;
    }
    onUriChanged(uri);
    return changed;
  }

  /// The place an address names: its text before the `?`.
  static String _placeOf(String address) {
    final end = address.indexOf('?');
    return end < 0 ? address : address.substring(0, end);
  }

  /// Moves to another session id — after the host closed with 4001 and the
  /// shell got a new one: the next connection opens on it, as a new page's.
  /// Call [onStop] and [onStart] afterwards to connect.
  void useSession(String appId) {
    _id = appId;
    contextExchanger.newPage();
    reconnectController.url = ReconnectController.socketUrl(
      baseWebSocketUrl,
      appId,
    );
  }

  // :: State Management

  /// Applies the scopes the host sent: a patch (`"~": true`) is merged into
  /// what the view has, any other replaces it.
  void applyScopes(List<dynamic> scopeList) {
    for (final scope in scopeList) {
      if (scope is! Map<String, dynamic>) continue;
      final vsid = scope['#'] as String?;
      if (vsid == null) continue;

      var viewBinding = viewMap[vsid];
      if (viewBinding == null) {
        viewBinding = ViewBinding(vsid);
        viewMap[vsid] = viewBinding;
      }
      viewGarbageCollector.sent(vsid);
      if (scope[scopePatchKey] == true) {
        viewBinding.mergeValues(scope);
      } else {
        viewBinding.setValues(Map<String, dynamic>.from(scope));
      }
    }
  }

  /// Applies a storage delta received from the server.
  void applyStorageDelta(Map<String, dynamic> storageDelta) {
    _applyStorageScope(
      storageDelta['session'] as Map<String, dynamic>?,
      sessionStorage,
    );
    _applyStorageScope(
      storageDelta['persistent'] as Map<String, dynamic>?,
      persistentStorage,
    );
    _applyStorageScope(
      storageDelta['persistent-secure'] as Map<String, dynamic>?,
      persistentStorage.secure,
      secure: true,
    );
  }

  /// The prefix the plain scopes refuse: the web and desktop shells keep the secure scope's values under it, next to
  /// the plain ones.
  static const secureKeyPrefix = 'sec.';

  void _applyStorageScope(
    Map<String, dynamic>? scope,
    ClientStorage target, {
    bool secure = false,
  }) {
    if (scope == null) return;
    for (final entry in scope.entries) {
      if (!secure && entry.key.startsWith(secureKeyPrefix)) {
        debugPrint(
          "[storage] a plain scope's key may not start with $secureKeyPrefix: ${entry.key}",
        );
        continue;
      }
      final ciphered = entry.value;
      if (ciphered is! String || ciphered.isEmpty) {
        // null, or a value that is no text: the key goes
        target.remove(entry.key);
        continue;
      }
      final String value;
      try {
        value = dataSecurity.b64Decipher(ciphered);
      } on ArgumentError {
        continue; // A value that does not authenticate is refused.
      }
      target.set(entry.key, value);
    }
  }

  // :: Submit

  /// Sends a view's event, with the form fields set since the last one.
  /// Refused while the page is not connected (from a drop until a handshake
  /// is answered): no request is made, nothing waits for the connection, and
  /// the fields set for it are dropped, so nothing the user did meanwhile
  /// runs later; the page shows the connection's state from the browser's
  /// scope (`error`). The page's own requests (its start, the keep-alive) are
  /// not refused. Whether it went.
  bool submit(String vsid, int eventId) {
    if (isOutdated) {
      // the alert's OK: a new page brings a client the host speaks to
      if (vsid == browserVsid && eventId == browserAlertOk) {
        onReload?.call();
      }
      return false;
    }
    return _send(vsid, eventId, silent: vsid == browserVsid);
  }

  /// As [submit], without the page's activity indicator. Whether it went.
  bool submitSilent(String vsid, int eventId) {
    if (isOutdated) return false;
    return _send(vsid, eventId, silent: true);
  }

  bool _send(String vsid, int eventId, {required bool silent}) {
    final own =
        vsid == browserVsid &&
        (eventId == browserStart || eventId == browserKeepAlive);
    final oldFormMap = formMap;
    formMap = {};
    if (contextExchanger.down && !own) {
      clientFiles.forgetIn(oldFormMap);
      return false;
    }
    contextExchanger.submit(oldFormMap, vsid, eventId, silent: silent);
    return true;
  }

  /// The page went down: the form fields its views set for an event that has
  /// not gone are dropped, with the files they name, so nothing the user did
  /// before the drop goes with an event after it; none is kept until a
  /// handshake is answered (see [setFormField]).
  void dropForm() {
    clientFiles.forgetIn(formMap);
    formMap = {};
  }

  /// The browser's keep-alive: a request of its own, with no form data.
  void submitKeepAlive() {
    if (isOutdated) return;
    contextExchanger.submit({}, browserVsid, browserKeepAlive, silent: true);
  }

  /// Sets a form field for the next event; while the page is not connected,
  /// none is kept (see [submit]).
  void setFormField(String vsid, String fieldName, dynamic fieldValue) {
    if (contextExchanger.down) return;
    _formDataOf(vsid)[fieldName] = fieldValue;
  }

  /// The form data of a view for the next event, made the first time.
  Map<String, dynamic> _formDataOf(String vsid) =>
      formMap.putIfAbsent(vsid, () => <String, dynamic>{})
          as Map<String, dynamic>;

  /// What the user typed in a field of a form (a generated emitter's
  /// writer): the value goes in the view's form data and the view's scope
  /// holds it, both under the field's [name], so the view shows what was
  /// typed and a value the host writes back is a change it sees. While the
  /// page is not connected neither is kept (see [submit]).
  void setField(String vsid, String name, dynamic value) {
    if (contextExchanger.down) return;
    setFormField(vsid, name, value);
    final view = viewMap[vsid];
    if (view == null) return;
    if (value == null) {
      view.removeField(name);
    } else {
      view.patchField(name, value);
    }
  }

  /// Keeps the files the user chose, until the host reads them, and tells
  /// what an event sends of each (its id, name, size and type); a generated
  /// emitter sends them so. None while the page is not connected: no event of
  /// it goes then, nor the files it would send.
  List<Map<String, Object>> chooseFiles(List<ClientFile> files) =>
      isConnected ? clientFiles.choose(files) : const [];

  /// The address of a download a scope carries (`{name, type, url}`), from
  /// the session's dispatcher address; `null` for none.
  String? downloadUrl(Object? download) {
    if (download is! Map || download['url'] is! String) return null;
    final base = Uri.parse(
      '${ReconnectController.socketUrl(baseWebSocketUrl, id).replaceFirst(RegExp('^ws'), 'http')}/',
    );
    return base.resolve(download['url'] as String).toString();
  }

  /// Sets a form field that travels ciphered with the connection key (e.g.
  /// `p.password`); it is ciphered when its request goes out.
  void setSecretFormField(String vsid, String fieldName, String fieldValue) {
    setFormField(vsid, fieldName, SecretValue(fieldValue));
  }

  /// The host does not speak this client's version: stop, and tell the user
  /// through the browser's alert.
  void markOutdated() => _stop(outdatedText);

  /// Another connection took the session over (close 4004): stop, and tell
  /// the user through the browser's alert.
  void markTakenOver() => _stop(takenOverText);

  /// The key pair of the connection cannot be made, and trying again fails
  /// the same way: stop, and tell the user through the browser's alert.
  void markInsecure() => _stop(insecureText);

  /// This client can't go on ([isOutdated]): nothing more is sent, it does
  /// not reconnect, and the browser's alert says why (its OK reloads).
  void _stop(String message) {
    if (isOutdated) return;
    isOutdated = true;
    isConnected = false;
    reconnectController.close();
    clientFiles.clear();
    final browserView = viewMap[browserVsid];
    if (browserView != null) {
      browserView.removeField('error');
      browserView.patchField('alertMessage', {
        'id': -1,
        'args': [message],
      });
    }
    onOutdated();
  }

  /// The host does not accept the session id (close 4001): the shell forgets
  /// it and reloads ([onSessionInvalid]); a refusal again, before the host
  /// answered a handshake, stops the client, instead of reloading forever.
  void sessionInvalid() {
    if (tabStorage.get(reloadedKey) != null) {
      tabStorage.remove(reloadedKey);
      markOutdated();
      return;
    }
    tabStorage.set(reloadedKey, '1');
    onSessionInvalid();
  }

  /// The host accepted this page's session: a later refusal may reload it
  /// again.
  void sessionAccepted() {
    tabStorage.remove(reloadedKey);
  }

  // :: Private helpers

  static void _noopSync() {}

  static void _defaultOnUriChanged(String uri) {}

  static WebSocketChannel _connectWebSocket(
    Uri uri,
    Iterable<String> protocols,
  ) => WebSocketChannel.connect(uri, protocols: protocols);

  static String _makeUniqueId() {
    final random = Random.secure();
    final bytes = List.generate(16, (_) => random.nextInt(256));
    return bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
  }
}
