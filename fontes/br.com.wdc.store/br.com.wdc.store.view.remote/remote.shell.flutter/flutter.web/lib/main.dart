import 'dart:async';
import 'dart:js_interop';

import 'package:web/web.dart' as web;

import 'package:material_ui/material_ui.dart';
import 'package:flutter_commons/flutter_commons.dart';
import 'package:flutter_web_plugins/flutter_web_plugins.dart';

import 'encrypted_web_storage.dart';

void main() async {
  // Disable Flutter's internal URL management — we handle navigation ourselves
  setUrlStrategy(null);

  // The language of the texts: the browser's, once
  await StoreI18n.init();

  final appId = await _resolveAppId();
  final protocol = web.window.location.protocol == 'http:' ? 'ws://' : 'wss://';
  final baseWsUrl = '$protocol${web.window.location.host}';

  // syncNamespace '~rf:' qualifies keys for WebSocket sync and isolates this
  // shell's data from other shells sharing the same origin.
  // Stored as '~rf:key' in localStorage; 'all()' strips the namespace.
  const syncNamespace = '~rf:';
  final secureStorage = EncryptedWebStorage(syncNamespace);
  await secureStorage.initialize();
  final persistentStorage = _webStorage(
    web.window.localStorage,
    syncNamespace,
    () => secureStorage,
  );
  // The session scope survives a page reload (the cart lives there), not the end of the tab.
  final sessionStorage = _webStorage(
    web.window.sessionStorage,
    syncNamespace,
    () => InMemoryClientStorage(),
  );

  // What the bridge keeps for itself in the tab, under a namespace of its own
  final tabStorage = _webStorage(
    web.window.sessionStorage,
    '~rb:',
    () => InMemoryClientStorage(),
  );

  final coordinator = ScopeCoordinator(
    CoordinatorConfig(
      appId: appId,
      sessionStorage: sessionStorage,
      persistentStorage: persistentStorage,
      tabStorage: tabStorage,
      history: _WindowHistory(),
      baseWebSocketUrl: baseWsUrl,
    ),
  );

  coordinator.onSessionInvalid = () {
    // Discards the stored app_id before reloading: the new page asks the host
    // for another one.
    web.window.sessionStorage.removeItem('app_id');
    web.window.location.reload();
  };
  coordinator.onReload = () => web.window.location.reload();

  registerAllViews(coordinator);

  runApp(const StoreApp());
}

/// The tab's session id: the one in its session storage (it survives F5), or, for a tab with none, its own from the
/// host (`/api/session/init`), each answer another, so two pages that load at the same instant never share one. A
/// host that does not answer (unreachable, full, or silent for 10 s) is asked again, waiting longer each time, up to
/// 30 s; each failed try is told in the console.
Future<String> _resolveAppId() async {
  final stored = web.window.sessionStorage.getItem('app_id');
  if (stored != null && stored.isNotEmpty) {
    return stored;
  }
  for (var wait = 1000; ; wait = wait * 2 > 30000 ? 30000 : wait * 2) {
    final timeout = web.AbortController();
    final timer = Timer(const Duration(seconds: 10), () => timeout.abort());
    try {
      final answer = await web.window
          .fetch(
            '/api/session/init'.toJS,
            web.RequestInit(cache: 'no-store', signal: timeout.signal),
          )
          .toDart;
      if (answer.ok) {
        final json = (await answer.json().toDart).dartify();
        final appId = json is Map ? json['appId'] : null;
        if (appId is String && appId.isNotEmpty) {
          web.window.sessionStorage.setItem('app_id', appId);
          return appId;
        }
        web.console.warn('[session] the host answered no session id'.toJS);
      } else {
        web.console.warn(
          '[session] no session id from the host: HTTP ${answer.status}'.toJS,
        );
      }
    } catch (error) {
      web.console.warn('[session] no session id from the host: $error'.toJS);
    } finally {
      timer.cancel();
    }
    await Future<void>.delayed(Duration(milliseconds: wait));
  }
}

class StoreApp extends StatelessWidget {
  const StoreApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: StoreI18n.text(MessageKeys.appName),
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: StoreTokens.primary),
        useMaterial3: true,
      ),
      home: const Scaffold(body: BrowserView()),
    );
  }
}

/// The browser's history of the page, over `window.history`: the address is
/// the location's hash, without `#`.
class _WindowHistory implements PageHistory {
  @override
  String get address {
    final hash = web.window.location.hash;
    return hash.length > 1 ? hash.substring(1) : '';
  }

  @override
  void push(String address) {
    final kept = [...trail, this.address];
    web.window.history.pushState(
      {'trail': kept.sublist(kept.length > 32 ? kept.length - 32 : 0)}.jsify(),
      '',
      '#$address',
    );
  }

  @override
  void replace(String address) => web.window.history.replaceState(
    web.window.history.state,
    '',
    '#$address',
  );

  @override
  List<String> get trail {
    final state = web.window.history.state.dartify();
    final trail = state is Map ? state['trail'] : null;
    return trail is List ? [for (final address in trail) '$address'] : const [];
  }

  @override
  void back() => web.window.history.back();

  @override
  void go(int delta) => web.window.history.go(delta);

  /// `popstate` fires on Back and Forward only, never on `pushState` or
  /// `replaceState`.
  @override
  void Function() listen(void Function(String address) onPop) {
    web.window.onpopstate = ((web.Event _) => onPop(address)).toJS;
    return () => web.window.onpopstate = null;
  }
}

/// A client storage scope over a browser [store]: keys live under [syncNamespace], which
/// `all()` strips. The `sec.` keys belong to the secure view (ciphertext) and stay out of `all()`.
DelegateClientStorage _webStorage(
  web.Storage store,
  String syncNamespace,
  ClientStorage Function() secureFactory,
) {
  final securePrefix = '${syncNamespace}sec.';
  return DelegateClientStorage(
    get: (key) => store.getItem('$syncNamespace$key'),
    set: (key, value) => store.setItem('$syncNamespace$key', value),
    remove: (key) => store.removeItem('$syncNamespace$key'),
    all: () {
      final result = <String, String>{};
      for (var i = 0; i < store.length; i++) {
        final rawKey = store.key(i);
        if (rawKey == null ||
            !rawKey.startsWith(syncNamespace) ||
            rawKey.startsWith(securePrefix)) {
          continue;
        }
        final v = store.getItem(rawKey);
        if (v != null) result[rawKey.substring(syncNamespace.length)] = v;
      }
      return result;
    },
    secureFactory: secureFactory,
  );
}
