import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';
import 'package:stream_channel/stream_channel.dart';
import 'package:web_socket_channel/web_socket_channel.dart';

/// A WebSocket channel the test drives: what the client sends is queued, and
/// the test pushes what the host says.
///
/// The browser's keep-alives are left out, as the conformance fixtures say:
/// the event `7b32e816a191:0:2` is removed from every message, and a message
/// left with nothing but its `requestId` is skipped.
class FakeChannel with StreamChannelMixin<dynamic> implements WebSocketChannel {
  final StreamController<dynamic> _incoming = StreamController<dynamic>();
  final List<String> _sent = [];
  Completer<void>? _sentSignal;
  late final FakeSink _sink = FakeSink(this);
  int? _closeCode;

  /// The host's [message] arrives.
  void receive(String message) => _incoming.add(message);

  /// The host closes the connection with [code].
  void serverClose(int code) {
    _closeCode = code;
    if (!_incoming.isClosed) _incoming.close();
  }

  /// The connection fails (the browser tells an error).
  void serverError() {
    if (!_incoming.isClosed) _incoming.addError(StateError('socket error'));
  }

  /// Whether the client closed the connection.
  bool get closedByClient => _sink._done.isCompleted;

  void _onSent(String message) {
    final decoded = jsonDecode(message) as Map<String, dynamic>;
    final events = decoded['event'];
    if (events is List) {
      events.remove('$browserVsid:$browserKeepAlive');
      if (events.isEmpty) decoded.remove('event');
    }
    if (decoded.keys.every((key) => key == 'requestId')) return;
    _sent.add(jsonEncode(decoded));
    _sentSignal?.complete();
    _sentSignal = null;
  }

  /// A binary frame the client sent, recorded as
  /// `{"binary": {"header": ..., "base64"?: ...}}`.
  void _onSentBinary(Uint8List frame) {
    final view = ByteData.sublistView(frame);
    final length = view.getUint32(0);
    final header = jsonDecode(utf8.decode(frame.sublist(4, 4 + length)));
    final bytes = frame.sublist(4 + length);
    final binary = <String, dynamic>{'header': header};
    if (bytes.isNotEmpty) binary['base64'] = base64Encode(bytes);
    _sent.add(jsonEncode({'binary': binary}));
    _sentSignal?.complete();
    _sentSignal = null;
  }

  /// The next message the client sends within [timeout], or null.
  Future<String?> nextSent(Duration timeout) async {
    final deadline = DateTime.now().add(timeout);
    while (_sent.isEmpty) {
      final left = deadline.difference(DateTime.now());
      if (left <= Duration.zero) return null;
      final signal = _sentSignal ??= Completer<void>();
      await signal.future.timeout(left, onTimeout: () {});
    }
    return _sent.removeAt(0);
  }

  @override
  Stream<dynamic> get stream => _incoming.stream;

  @override
  WebSocketSink get sink => _sink;

  @override
  Future<void> get ready => Future.value();

  @override
  String? get protocol => 'wdc';

  @override
  int? get closeCode => _closeCode;

  @override
  String? get closeReason => null;
}

class FakeSink implements WebSocketSink {
  final FakeChannel _channel;
  final Completer<void> _done = Completer<void>();

  FakeSink(this._channel);

  @override
  void add(dynamic data) {
    if (data is String) {
      _channel._onSent(data);
    } else {
      _channel._onSentBinary(Uint8List.fromList(data as List<int>));
    }
  }

  @override
  void addError(Object error, [StackTrace? stackTrace]) {}

  @override
  Future<void> addStream(Stream<dynamic> stream) => stream.forEach(add);

  @override
  Future<void> close([int? closeCode, String? closeReason]) {
    _channel._closeCode ??= closeCode ?? 1000;
    if (!_done.isCompleted) {
      _done.complete();
      if (!_channel._incoming.isClosed) _channel._incoming.close();
    }
    return _done.future;
  }

  @override
  Future<void> get done => _done.future;
}
