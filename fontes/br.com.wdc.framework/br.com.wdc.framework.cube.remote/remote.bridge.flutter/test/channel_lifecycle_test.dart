// The bridge's side of protocol version 2 beyond the conformance fixtures:
// secret form fields, reconnection, and the refusal by close code alone.
import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

import 'support/fake_channel.dart';

const _appId = 'lifecycle.session';
const _timeout = Duration(seconds: 2);
const _handshakeKeys = {
  'requestId',
  'newPage',
  'path',
  'clientKey',
  'appId',
  'protocol',
};

class _Host {
  final List<FakeChannel> channels = [];
  final List<Uri> uris = [];
  late final ScopeCoordinator coordinator;
  final InMemoryClientStorage persistent = InMemoryClientStorage();
  Uint8List? key;

  _Host() {
    coordinator = ScopeCoordinator(
      CoordinatorConfig(
        appId: _appId,
        baseWebSocketUrl: 'ws://lifecycle.invalid',
        persistentStorage: persistent,
        connectChannel: (uri, protocols) {
          uris.add(uri);
          final channel = FakeChannel();
          channels.add(channel);
          return channel;
        },
      ),
    );
  }

  FakeChannel get channel => channels.last;

  Future<Map<String, dynamic>> nextSent() async {
    final sent = await channel.nextSent(_timeout);
    expect(sent, isNotNull, reason: 'the client sent nothing');
    return jsonDecode(sent!) as Map<String, dynamic>;
  }

  /// Answers the handshake the client sent on the current channel.
  Future<void> answerHandshake() async {
    final hello = await nextSent();
    expect(hello.keys.toSet(), _handshakeKeys);
    final pair = ChannelCrypto.newKeyPair();
    key = ChannelCrypto.deriveKey(
      pair.privateKey,
      ChannelCrypto.decodePublicKey(hello['clientKey'] as String),
      _appId,
    );
    channel.receive(
      jsonEncode({
        'requestId': hello['requestId'],
        'protocol': 3,
        'serverKey': ChannelCrypto.encodePublicKey(pair.publicKey),
      }),
    );
    await pumpEventQueue();
  }
}

void main() {
  test(
    'a secret field made before the handshake goes out ciphered after it',
    () async {
      final host = _Host();
      host.coordinator.onStart();
      host.coordinator.setSecretFormField(
        'c677cda52d14:1',
        'p.password',
        'pa55',
      );
      host.coordinator.submit('c677cda52d14:1', 1);
      await pumpEventQueue();

      await host.answerHandshake();
      final request = await host.nextSent();
      final form = request['c677cda52d14:1'] as Map<String, dynamic>;
      final password = form['p.password'] as String;
      expect(password, isNot('pa55'));
      expect(ChannelCrypto.decipher(host.key!, password), 'pa55');
      expect(request['event'], ['$browserVsid:-1', 'c677cda52d14:1:1']);
      host.coordinator.onStop();
    },
  );

  test(
    'a reconnection agrees on a new key and ciphers the bootstrap storage with it',
    () async {
      final host = _Host();
      host.persistent.set('authToken', 'tok-1');
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.answerHandshake();
      final firstKey = host.key!;
      final first = await host.nextSent();
      final firstToken =
          (first['storage'] as Map)['persistent']['authToken'] as String;
      expect(ChannelCrypto.decipher(firstKey, firstToken), 'tok-1');
      host.channel.receive(jsonEncode({'requestId': first['requestId']}));
      await pumpEventQueue();

      host.channel.serverClose(1006);
      await pumpEventQueue();
      expect(host.coordinator.isConnected, isFalse);
      host.coordinator.connect();
      await pumpEventQueue();
      expect(host.channels, hasLength(2));

      await host.answerHandshake();
      expect(host.key, isNot(firstKey));
      // nothing waited: the storage goes with a keep-alive
      final bootstrap = await host.nextSent();
      expect(bootstrap.containsKey('event'), isFalse);
      final token =
          (bootstrap['storage'] as Map)['persistent']['authToken'] as String;
      expect(ChannelCrypto.decipher(host.key!, token), 'tok-1');
      expect(
        () => ChannelCrypto.decipher(firstKey, token),
        throwsArgumentError,
      );
      host.coordinator.onStop();
    },
  );

  test(
    'close 4002 alone marks the app out of date, with no reconnection',
    () async {
      final host = _Host();
      var outdated = 0;
      host.coordinator.onOutdated = () => outdated++;
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.nextSent();

      host.channel.serverClose(closeUnsupportedProtocol);
      await pumpEventQueue();
      expect(host.coordinator.isOutdated, isTrue);
      expect(outdated, 1);
      expect(host.coordinator.viewMap[browserVsid]!.values['alertMessage'], {
        'id': -1,
        'args': [outdatedMessage],
      });
      host.coordinator.connect();
      await pumpEventQueue();
      expect(host.channels, hasLength(1));
      host.coordinator.onStop();
    },
  );

  test(
    'close 4004: another instance took the session over; this one stops, says why, and does not reconnect',
    () async {
      final host = _Host();
      var outdated = 0;
      host.coordinator.onOutdated = () => outdated++;
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.nextSent();

      host.channel.serverClose(closeSessionReplaced);
      await pumpEventQueue();
      expect(host.coordinator.isOutdated, isTrue);
      expect(outdated, 1);
      expect(host.coordinator.viewMap[browserVsid]!.values['alertMessage'], {
        'id': -1,
        'args': [takenOverMessage],
      });
      host.coordinator.connect();
      await pumpEventQueue();
      expect(host.channels, hasLength(1));
      host.coordinator.onStop();
    },
  );

  test(
    'after close 4001, the shell moves to a new session id and the next connection opens on it',
    () async {
      final host = _Host();
      host.coordinator.onSessionInvalid = () {
        host.coordinator.useSession('second.session');
        host.coordinator.onStop();
        host.coordinator.onStart();
      };
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.nextSent();

      host.channel.serverClose(closeReloadRequired);
      await pumpEventQueue();

      expect(host.coordinator.id, 'second.session');
      expect(host.uris.last.path, '/dispatcher/second');
      expect(host.uris.first.path, '/dispatcher/lifecycle');
      final hello = await host.nextSent();
      expect(hello.keys.toSet(), _handshakeKeys);
      expect(hello['appId'], 'second.session');
      host.coordinator.onStop();
    },
  );

  test('a server key that is not a P-256 point drops the connection', () async {
    final host = _Host();
    host.coordinator.onStart();
    await pumpEventQueue();
    await host.nextSent();
    host.channel.receive(
      jsonEncode({'requestId': -1, 'protocol': 3, 'serverKey': 'AAAA'}),
    );
    await pumpEventQueue();
    expect(host.coordinator.isConnected, isFalse);
    expect(host.coordinator.dataSecurity.isReady, isFalse);
    expect(host.channel.closedByClient, isTrue);
    expect(
      await host.channel.nextSent(const Duration(milliseconds: 200)),
      isNull,
    );
    host.coordinator.onStop();
  });

  test(
    'a navigation held for its pending loads is applied when they take longer than the hold',
    () async {
      final host = _Host();
      final navigated = <String>[];
      host.coordinator.onUriChanged = navigated.add;
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.answerHandshake();
      await host.nextSent();

      host.channel.receive(
        jsonEncode({
          'uri': 'home',
          'pending': true,
          'scopes': [
            {'#': 'aaaaaaaaaaaa:1', 'name': 'A'},
          ],
        }),
      );
      host.channel.receive(
        jsonEncode({
          'pending': true,
          'scopes': [
            {'#': 'aaaaaaaaaaaa:1', '~': true, 'quantity': 1},
          ],
        }),
      );
      await Future<void>.delayed(const Duration(milliseconds: 200));
      expect(host.coordinator.viewMap['aaaaaaaaaaaa:1'], isNull);
      expect(navigated, isEmpty);

      await Future<void>.delayed(pendingHold);
      expect(host.coordinator.viewMap['aaaaaaaaaaaa:1']!.values, {
        '#': 'aaaaaaaaaaaa:1',
        'name': 'A',
        'quantity': 1,
      });
      expect(navigated, ['home']);

      // The hold is over: what comes while the loads are still pending is
      // applied at once.
      host.channel.receive(
        jsonEncode({
          'pending': true,
          'scopes': [
            {'#': 'aaaaaaaaaaaa:1', '~': true, 'quantity': 2},
          ],
        }),
      );
      await pumpEventQueue();
      expect(host.coordinator.viewMap['aaaaaaaaaaaa:1']!.values['quantity'], 2);
      host.coordinator.onStop();
    },
  );

  test(
    'what is held when the connection drops is applied, its storage included',
    () async {
      final host = _Host();
      final navigated = <String>[];
      host.coordinator.onUriChanged = navigated.add;
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.answerHandshake();
      await host.nextSent();

      host.channel.receive(
        jsonEncode({
          'uri': 'home',
          'pending': true,
          'scopes': [
            {'#': 'aaaaaaaaaaaa:1', 'name': 'A'},
          ],
          'storage': {
            'persistent': {'token': ChannelCrypto.cipher(host.key!, 't-1')},
          },
        }),
      );
      await pumpEventQueue();
      expect(host.coordinator.viewMap['aaaaaaaaaaaa:1'], isNull);
      expect(host.persistent.get('token'), isNull);

      host.channel.serverClose(1006);
      await pumpEventQueue();
      expect(host.persistent.get('token'), 't-1');
      expect(host.coordinator.viewMap['aaaaaaaaaaaa:1']!.values['name'], 'A');
      expect(navigated, ['home']);
      host.coordinator.onStop();
    },
  );

  test(
    "a plain scope's key with the prefix the secure scope is kept under is refused",
    () {
      final host = _Host();
      host.persistent.set('sec.token', 'kept');
      host.persistent.set('theme', 'dark');

      host.coordinator.applyStorageDelta({
        'persistent': {'sec.token': null, 'theme': null},
      });

      expect(host.persistent.get('sec.token'), 'kept');
      expect(host.persistent.get('theme'), isNull);

      host.coordinator.applyStorageDelta({
        'persistent-secure': {'sec.token': null},
      });
      expect(host.persistent.secure.get('sec.token'), isNull);
    },
  );

  test(
    'a session the host could not make (1011) waits longer each time: only an answer after the handshake starts the count over',
    () async {
      final host = _Host();
      host.coordinator.onStart();
      await pumpEventQueue();
      final reconnect = host.coordinator.reconnectController;

      await host.answerHandshake();
      host.channel.serverClose(1011);
      await pumpEventQueue();
      expect(reconnect.count, 1);

      host.coordinator.connect();
      await pumpEventQueue();
      await host.answerHandshake();
      reconnect
          .check(); // a tick with the socket open pauses, and keeps the count
      expect(reconnect.count, 1);
      host.channel.serverClose(1011);
      await pumpEventQueue();
      expect(reconnect.count, 2, reason: 'the wait grows');

      host.coordinator.connect();
      await pumpEventQueue();
      await host.answerHandshake();
      expect(
        reconnect.count,
        2,
        reason: 'a handshake answered proves nothing yet',
      );
      host.channel.receive(jsonEncode({'requestId': 0}));
      await pumpEventQueue();
      expect(
        reconnect.count,
        0,
        reason: 'the host answered: the session works',
      );
      host.coordinator.onStop();
    },
  );

  test(
    "once stopped, the client sends nothing, and the alert's OK reloads the page, in the application's words",
    () async {
      final host = _Host();
      var reloads = 0;
      host.coordinator.onReload = () => reloads++;
      host.coordinator.outdatedText = 'Esta página está desatualizada.';
      host.coordinator.onStart();
      await pumpEventQueue();
      await host.nextSent();

      host.channel.serverClose(closeUnsupportedProtocol);
      await pumpEventQueue();
      expect(host.coordinator.viewMap[browserVsid]!.values['alertMessage'], {
        'id': -1,
        'args': ['Esta página está desatualizada.'],
      });

      host.coordinator.submit('c0ffee000001:1', 1);
      host.coordinator.submit(browserVsid, browserAlertOk);
      expect(reloads, 1);
      host.coordinator.onStop();
    },
  );

  test(
    "without a browser history, the host's address is the client's path",
    () async {
      final host = _Host();
      final navigated = <String>[];
      host.coordinator.onUriChanged = navigated.add;
      host.coordinator.path = 'kept?sign=k';
      host.coordinator.onStart();
      await pumpEventQueue();
      final hello = await host.channel.nextSent(_timeout);
      expect((jsonDecode(hello!) as Map)['path'], 'kept?sign=k');
      host.channel.receive(
        jsonEncode({
          'requestId': -1,
          'protocol': 3,
          'serverKey': ChannelCrypto.encodePublicKey(
            ChannelCrypto.newKeyPair().publicKey,
          ),
        }),
      );
      await pumpEventQueue();
      final start = await host.nextSent();
      expect((start[browserVsid] as Map)['p.path'], 'kept?sign=k');

      host.channel.receive(
        jsonEncode({'requestId': start['requestId'], 'uri': 'home?sign=h'}),
      );
      await pumpEventQueue();
      expect(host.coordinator.path, 'home?sign=h');
      expect(navigated, ['home?sign=h']);
      host.coordinator.onStop();
    },
  );
}
