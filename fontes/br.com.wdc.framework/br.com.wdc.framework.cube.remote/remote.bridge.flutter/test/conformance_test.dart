// Runs the client fixtures of the remote protocol (../conformance/client/*.json,
// described in ../conformance/README.md) against the bridge, over a fake
// WebSocket channel the test controls and a fake browser history.
//
// The history fixtures (14, 15) run over that fake history: the bridge drives
// a PageHistory, which the web shell implements over window.history; on
// desktop and mobile there is none, and the bridge only keeps the address.
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

import 'support/fake_channel.dart';

const _appId = 'conformance.session';
const _quietPeriod = Duration(milliseconds: 300);
const _expectTimeout = Duration(seconds: 2);
const _reconnectTimeout = Duration(seconds: 6);

/// Why a fixture does not run against this bridge, by file name.
const _skipped = <String, String>{};

void main() {
  final fixtures =
      Directory('../conformance/client')
          .listSync()
          .whereType<File>()
          .where((f) => f.path.endsWith('.json'))
          .toList()
        ..sort((a, b) => a.path.compareTo(b.path));

  test('the client fixtures are there', () {
    expect(fixtures, isNotEmpty);
  });

  for (final file in fixtures) {
    final fixture = jsonDecode(file.readAsStringSync()) as Map<String, dynamic>;
    final name = file.uri.pathSegments.last;
    test(
      '$name: ${fixture['description']}',
      () async {
        final runner = _Runner();
        final steps = fixture['steps'] as List<dynamic>;
        try {
          for (var i = 0; i < steps.length; i++) {
            try {
              await runner.run(steps[i] as Map<String, dynamic>);
            } on TestFailure catch (failure) {
              fail('step ${i + 1} ${jsonEncode(steps[i])}: ${failure.message}');
            }
          }
        } finally {
          runner.stop();
        }
      },
      skip: _skipped[name],
      timeout: const Timeout(Duration(seconds: 60)),
    );
  }
}

/// What the tab keeps across reloads of the page: the application's storage
/// and the bridge's own.
class _Tab {
  final _Store session = _Store();
  final _Store persistent = _Store();
  final InMemoryClientStorage own = InMemoryClientStorage();
}

/// A storage scope whose secure view is apart from it, as the shells' are.
class _Store extends InMemoryClientStorage {
  @override
  final InMemoryClientStorage secure = InMemoryClientStorage();
}

/// The browser's history of the page: its entries, and the one it is at.
class _FakeHistory implements PageHistory {
  final List<String> entries;
  final List<List<String>> trails = [[]];
  int index = 0;
  final List<void Function(String)> _listeners = [];

  _FakeHistory(String address) : entries = [address];

  @override
  String get address => entries[index];

  @override
  void push(String address) {
    entries.removeRange(index + 1, entries.length);
    trails.removeRange(index + 1, trails.length);
    final trail = [...trails[index], entries[index]];
    trails.add(trail.sublist(trail.length > 32 ? trail.length - 32 : 0));
    entries.add(address);
    index++;
  }

  @override
  void replace(String address) {
    entries[index] = address;
  }

  @override
  void Function() listen(void Function(String address) onPop) {
    _listeners.add(onPop);
    return () => _listeners.remove(onPop);
  }

  @override
  List<String> get trail => trails[index];

  /// Back, the user's or the page's own.
  @override
  void back() => go(-1);

  @override
  void go(int delta) {
    index += delta;
    for (final listener in List.of(_listeners)) {
      listener(address);
    }
  }
}

/// A file in memory whose reads wait for [release], when given: a read the
/// fixture holds ends only once it releases the files (`releaseFiles`).
class _HeldFile extends BytesClientFile {
  _HeldFile(super.name, super.bytes, {super.type, this.release});

  final Future<void>? release;

  @override
  Future<Uint8List> read(int start, int end) async {
    await release;
    return super.read(start, end);
  }
}

class _Runner {
  final _Tab tab = _Tab();
  final List<FakeChannel> channels = [];
  ScopeCoordinator? _coordinator;
  late _FakeHistory history;
  int historyBase = 0;
  bool reloaded = false;
  final Map<String, Object?> captures = {};

  /// Completes once the fixture releases the files it chose held.
  final Completer<void> _filesReleased = Completer<void>();

  /// The client's handshake key, once sent.
  String? clientKey;

  /// The connection key, once the runner answered the handshake.
  Uint8List? connectionKey;

  ScopeCoordinator get coordinator => _coordinator!;

  FakeChannel get channel => channels.last;

  ClientStorage _storeOf(String scope) => switch (scope) {
    'session' => tab.session,
    'persistent' => tab.persistent,
    'persistent-secure' => tab.persistent.secure,
    final other => throw ArgumentError('Unknown storage scope $other'),
  };

  /// A new page in the tab: the tab's storage stays.
  Future<void> _start(Map<String, dynamic> start) async {
    _coordinator?.onStop();
    locale = _localeOf(start['locale'] as Map<String, dynamic>?);
    history = _FakeHistory(start['hash'] as String? ?? '');
    historyBase = history.entries.length;
    final kept = start['kept'] as Map<String, dynamic>? ?? const {};
    for (final scope in kept.entries) {
      for (final entry in (scope.value as Map<String, dynamic>).entries) {
        _storeOf(scope.key).set(entry.key, entry.value as String);
      }
    }
    final coordinator = ScopeCoordinator(
      CoordinatorConfig(
        appId: _appId,
        baseWebSocketUrl: 'ws://conformance.invalid',
        sessionStorage: tab.session,
        persistentStorage: tab.persistent,
        tabStorage: tab.own,
        history: history,
        connectChannel: (uri, protocols) {
          final channel = FakeChannel();
          channels.add(channel);
          return channel;
        },
        locale: () => locale,
        newKeyPair: start['keyPairFails'] == true
            ? () => throw StateError(
                'the key pair of the connection cannot be made',
              )
            : null,
      ),
    );
    coordinator.onSessionInvalid = () => reloaded = true;
    _coordinator = coordinator;
    reloaded = false;
    final before = channels.length;
    coordinator.onStart();
    await pumpEventQueue();
    expect(channels.length, greaterThan(before), reason: 'no socket opened');
  }

  /// The page's language and time zone, as the fixture gives them; none
  /// unless it does.
  ClientLocale locale = ClientLocale.unknown;

  static ClientLocale _localeOf(Map<String, dynamic>? told) => told == null
      ? ClientLocale.unknown
      : ClientLocale(
          language: told['language'] as String?,
          timeZone: told['timeZone'] as String?,
        );

  Future<void> run(Map<String, dynamic> step) async {
    if (step.containsKey('start')) {
      await _start(step['start'] as Map<String, dynamic>);
    } else if (step.containsKey('setLocale')) {
      locale = _localeOf(step['setLocale'] as Map<String, dynamic>);
    } else if (step.containsKey('expectSent')) {
      final sent = await channel.nextSent(_expectTimeout);
      expect(sent, isNotNull, reason: 'the client sent nothing');
      final message = jsonDecode(sent!) as Map<String, dynamic>;
      if (message.containsKey('clientKey')) {
        clientKey = message['clientKey'] as String?;
      }
      _decipherStorage(message);
      _match(_substitute(step['expectSent']), message, r'$');
    } else if (step.containsKey('expectNothingSent')) {
      final sent = await channel.nextSent(_quietPeriod);
      expect(sent, isNull, reason: 'the client sent $sent');
    } else if (step.containsKey('receive')) {
      final message = _resolve(_substitute(step['receive']));
      _cipherStorage(message as Map<String, dynamic>);
      channel.receive(jsonEncode(message));
      await pumpEventQueue();
    } else if (step.containsKey('setField')) {
      final field = step['setField'] as Map<String, dynamic>;
      coordinator.setFormField(
        _substitute(field['vsid']) as String,
        field['name'] as String,
        field['value'],
      );
    } else if (step.containsKey('chooseFiles')) {
      final choose = step['chooseFiles'] as Map<String, dynamic>;
      final files = <ClientFile>[
        for (final file in choose['files'] as List)
          _HeldFile(
            (file as Map<String, dynamic>)['name'] as String,
            base64Decode(file['base64'] as String),
            type: (file['type'] as String?) ?? '',
            release: file['held'] == true ? _filesReleased.future : null,
          ),
      ];
      final chosen = coordinator.chooseFiles(files);
      if (choose.containsKey('expectChosen')) {
        _match(_substitute(choose['expectChosen']), chosen, r'$.chosen');
      }
      coordinator.setFormField(
        _substitute(choose['vsid']) as String,
        choose['name'] as String,
        chosen,
      );
    } else if (step.containsKey('releaseFiles')) {
      if (!_filesReleased.isCompleted) _filesReleased.complete();
      await pumpEventQueue();
    } else if (step.containsKey('fire')) {
      final fire = step['fire'] as Map<String, dynamic>;
      coordinator.submit(
        _substitute(fire['vsid']) as String,
        (fire['event'] as num).toInt(),
      );
      await pumpEventQueue();
    } else if (step.containsKey('expectScope')) {
      final expected = step['expectScope'] as Map<String, dynamic>;
      final vsid = _substitute(expected['vsid']) as String;
      final scope = coordinator.viewMap[vsid];
      expect(scope, isNotNull, reason: 'no scope $vsid');
      _match(_substitute(expected['scope']), scope!.values, r'$');
    } else if (step.containsKey('mount')) {
      coordinator.viewGarbageCollector.mount(
        _substitute(step['mount']) as String,
      );
    } else if (step.containsKey('unmount')) {
      coordinator.viewGarbageCollector.unmount(
        _substitute(step['unmount']) as String,
      );
    } else if (step.containsKey('expectNoView')) {
      final vsid = _substitute(step['expectNoView']) as String;
      expect(
        coordinator.viewMap.containsKey(vsid),
        isFalse,
        reason: 'the view $vsid is still there',
      );
    } else if (step.containsKey('expectOutdated')) {
      expect(coordinator.isOutdated, step['expectOutdated']);
    } else if (step.containsKey('closeSocket')) {
      channel.serverClose((step['closeSocket'] as num).toInt());
      await pumpEventQueue();
    } else if (step.containsKey('socketError')) {
      channel.serverError();
      await pumpEventQueue();
    } else if (step.containsKey('expectReconnect')) {
      final before = channels.length;
      final deadline = DateTime.now().add(_reconnectTimeout);
      while (channels.length == before && DateTime.now().isBefore(deadline)) {
        await Future<void>.delayed(const Duration(milliseconds: 20));
      }
      expect(
        channels.length,
        greaterThan(before),
        reason: 'the client did not connect again',
      );
      await pumpEventQueue();
    } else if (step.containsKey('expectNoReconnect')) {
      final before = channels.length;
      await Future<void>.delayed(_reconnectTimeout);
      expect(channels.length, before, reason: 'the client connected again');
    } else if (step.containsKey('expectKept')) {
      await Future<void>.delayed(const Duration(milliseconds: 50));
      final expected = step['expectKept'] as Map<String, dynamic>;
      for (final scope in expected.entries) {
        _match(
          _substitute(scope.value),
          Map<String, dynamic>.from(_storeOf(scope.key).all),
          '\$.${scope.key}',
        );
      }
    } else if (step.containsKey('expectAddress')) {
      final expected = step['expectAddress'] as Map<String, dynamic>;
      expect(history.address, expected['hash'], reason: 'the address');
      expect(
        history.entries.length - historyBase,
        expected['entries'],
        reason: 'the entries added',
      );
      if (expected['at'] is int) {
        expect(history.index, expected['at'], reason: 'where the tab is');
      }
    } else if (step.containsKey('back')) {
      history.back();
      await pumpEventQueue();
    } else if (step.containsKey('expectReload')) {
      expect(reloaded, step['expectReload'], reason: 'reloaded');
    } else {
      throw ArgumentError('Unknown step $step');
    }
  }

  void stop() {
    _coordinator?.onStop();
  }

  /// The captured values in place of `${name}`: a whole value takes the
  /// captured one as it is, a part of a string its text.
  Object? _substitute(Object? value) {
    if (value is Map) {
      return {
        for (final e in value.entries)
          _substitute(e.key) as String: _substitute(e.value),
      };
    }
    if (value is List) {
      return [for (final item in value) _substitute(item)];
    }
    if (value is String) {
      final whole = RegExp(r'^\$\{(\w+)\}$').firstMatch(value);
      if (whole != null) return _captured(whole.group(1)!);
      return value.replaceAllMapped(
        RegExp(r'\$\{(\w+)\}'),
        (m) => '${_captured(m.group(1)!)}',
      );
    }
    return value;
  }

  Object? _captured(String name) {
    expect(
      captures.containsKey(name),
      isTrue,
      reason: 'nothing captured as $name',
    );
    return captures[name];
  }

  /// What the runner sends, with `$serverKey` replaced by a new key.
  Object? _resolve(Object? value) {
    if (value is Map) {
      return {
        for (final e in value.entries) e.key as String: _resolve(e.value),
      };
    }
    if (value is List) {
      return [for (final item in value) _resolve(item)];
    }
    if (value == r'$serverKey') {
      final pair = ChannelCrypto.newKeyPair();
      connectionKey = ChannelCrypto.deriveKey(
        pair.privateKey,
        ChannelCrypto.decodePublicKey(clientKey!),
        _appId,
      );
      return ChannelCrypto.encodePublicKey(pair.publicKey);
    }
    return value;
  }

  /// The `storage` the client sent, deciphered with the connection key: a
  /// fixture names its values in clear.
  void _decipherStorage(Map<String, dynamic> message) {
    final storage = message['storage'];
    if (storage is! Map) return;
    for (final scope in storage.values) {
      final entries = scope as Map<String, dynamic>;
      for (final key in entries.keys.toList()) {
        entries[key] = ChannelCrypto.decipher(
          connectionKey!,
          entries[key] as String,
        );
      }
    }
  }

  /// The `storage` the runner sends, ciphered with the connection key, as a
  /// host sends it; a `null` stays a removal.
  void _cipherStorage(Map<String, dynamic> message) {
    final storage = message['storage'];
    if (storage is! Map) return;
    for (final scope in storage.values) {
      final entries = scope as Map<String, dynamic>;
      for (final key in entries.keys.toList()) {
        final value = entries[key];
        if (value is String) {
          entries[key] = ChannelCrypto.cipher(connectionKey!, value);
        }
      }
    }
  }

  /// The matching rules of conformance/README.md.
  void _match(Object? expected, Object? actual, String path) {
    if (expected is String && expected.startsWith(r'$capture:')) {
      captures[expected.substring(r'$capture:'.length)] = actual;
    } else if (expected is Map) {
      expect(actual, isA<Map<String, dynamic>>(), reason: path);
      final actualMap = actual as Map<String, dynamic>;
      for (final entry in expected.entries) {
        final field = '$path.${entry.key}';
        if (entry.value == r'$absent') {
          expect(
            actualMap.containsKey(entry.key),
            isFalse,
            reason: '$field is present: ${actualMap[entry.key]}',
          );
        } else {
          expect(
            actualMap.containsKey(entry.key),
            isTrue,
            reason: '$field is absent',
          );
          if (entry.key == 'scopes') {
            _matchById(entry.value, actualMap[entry.key], field);
          } else if (entry.key == 'releasedViews' ||
              entry.key == 'activeViews') {
            expect(
              (actualMap[entry.key] as List).toSet(),
              (entry.value as List).toSet(),
              reason: field,
            );
          } else {
            _match(entry.value, actualMap[entry.key], field);
          }
        }
      }
    } else if (expected is List) {
      expect(actual, isA<List<dynamic>>(), reason: path);
      final actualList = actual as List;
      expect(actualList.length, expected.length, reason: '$path length');
      for (var i = 0; i < expected.length; i++) {
        _match(expected[i], actualList[i], '$path[$i]');
      }
    } else if (expected == r'$any') {
      // Any present value.
    } else if (expected == r'$string') {
      expect(actual, isA<String>(), reason: path);
    } else if (expected == r'$number') {
      expect(actual, isA<num>(), reason: path);
    } else {
      expect(actual, expected, reason: path);
    }
  }

  /// Scopes match by `#`, with the same number of them.
  void _matchById(Object? expected, Object? actual, String path) {
    expect(actual, isA<List<dynamic>>(), reason: path);
    final expectedList = expected as List;
    final actualList = actual as List;
    expect(actualList.length, expectedList.length, reason: '$path length');
    for (final scope in expectedList) {
      final id = (scope as Map)['#'];
      final found = actualList.where((s) => s is Map && s['#'] == id);
      expect(found, isNotEmpty, reason: '$path has no scope $id');
      _match(scope, found.first, '$path[$id]');
    }
  }
}
