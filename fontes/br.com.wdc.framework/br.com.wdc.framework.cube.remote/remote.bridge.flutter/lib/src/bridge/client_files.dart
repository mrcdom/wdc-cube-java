import 'dart:convert';
import 'dart:typed_data';

/// A file the user chose: its name, size and type, and its bytes read a piece
/// at a time. A shell gives what its file picker made ([BytesClientFile] for a
/// file read into memory).
abstract class ClientFile {
  String get name;
  int get size;
  String get type;

  /// The bytes from [start] to [end].
  Future<Uint8List> read(int start, int end);
}

/// A file whose bytes are in memory.
class BytesClientFile implements ClientFile {
  BytesClientFile(this.name, this.bytes, {this.type = ''});

  @override
  final String name;
  @override
  final String type;
  final Uint8List bytes;

  @override
  int get size => bytes.length;

  @override
  Future<Uint8List> read(int start, int end) async =>
      Uint8List.sublistView(bytes, start, end);
}

/// How far a file being sent has gone.
class FileProgress {
  const FileProgress(this.id, this.name, this.sent, this.total, this.done);

  final String id;
  final String name;
  final int sent;
  final int total;
  final bool done;
}

/// A file's piece: four bytes (big-endian) with the length of the header, the
/// header (JSON), then the bytes.
Uint8List fileFrame(Map<String, Object> header, [Uint8List? bytes]) {
  final head = utf8.encode(jsonEncode(header));
  final piece = bytes ?? Uint8List(0);
  final frame = Uint8List(4 + head.length + piece.length);
  ByteData.sublistView(frame).setUint32(0, head.length);
  frame.setAll(4, head);
  frame.setAll(4 + head.length, piece);
  return frame;
}

/// The files the user chose, kept by id until the host reads them, and the
/// answers to the host's requests (`fileRequests`): the bytes it asks for, in
/// pieces of [piece] bytes, one file after the other.
class ClientFiles {
  /// The size of the pieces a file goes in.
  static const piece = 32 * 1024;

  final Map<String, ClientFile> _files = {};
  final List<void Function(FileProgress)> _listeners = [];
  Future<void> _sending = Future.value();
  int _ids = 0;

  /// Keeps the files the user chose, and tells what an event sends of each:
  /// its id, name, size and type.
  List<Map<String, Object>> choose(List<ClientFile> chosen) {
    return [
      for (final file in chosen)
        () {
          final id = 'c${++_ids}';
          _files[id] = file;
          return <String, Object>{
            'id': id,
            'name': file.name,
            'size': file.size,
            'type': file.type,
          };
        }(),
    ];
  }

  /// Tells [listener] how each file goes; returns what stops telling it.
  void Function() onProgress(void Function(FileProgress) listener) {
    _listeners.add(listener);
    return () => _listeners.remove(listener);
  }

  /// Forgets every file the user chose.
  void clear() => _files.clear();

  /// Forgets the files the form fields of [formMap] name (an event's files, a
  /// list of them): their event never went.
  void forgetIn(Map<String, dynamic> formMap) {
    void forget(Object? value) {
      if (value is List) {
        value.forEach(forget);
      } else if (value is Map &&
          value['id'] is String &&
          value['size'] is num) {
        _files.remove(value['id']);
      }
    }

    for (final form in formMap.values) {
      if (form is Map) form.values.forEach(forget);
    }
  }

  /// Answers the host's requests, after the ones already going out. [send]
  /// puts a frame on the connection the requests came on, and says false once
  /// that connection is gone: the rest is not sent (the host fails those
  /// reads).
  Future<void> answer(List<dynamic> requests, bool Function(Uint8List) send) {
    return _sending = _sending.then((_) async {
      for (final request in requests) {
        if (request is Map && !await _answerOne(request, send)) {
          return;
        }
      }
    });
  }

  Future<bool> _answerOne(Map request, bool Function(Uint8List) send) async {
    final number = request['request'];
    final id = request['id'];
    final limit = request['limit'];
    if (number is! num || id is! String || limit is! num) return true;
    final asked = number.toInt();
    final head = request['head'] == true;
    final file = _files[id];
    if (file == null) {
      return send(fileFrame({'request': asked, 'failed': 'gone'}));
    }
    if (!head && file.size > limit) {
      return send(fileFrame({'request': asked, 'failed': 'tooLarge'}));
    }
    final total = head
        ? (file.size < limit ? file.size : limit.toInt())
        : file.size;
    var sent = 0;
    do {
      final end = sent + piece < total ? sent + piece : total;
      Uint8List bytes;
      try {
        bytes = await file.read(sent, end);
      } catch (_) {
        return send(fileFrame({'request': asked, 'failed': 'unreadable'}));
      }
      final last = end >= total;
      if (!send(fileFrame({'request': asked, 'last': last}, bytes))) {
        return false;
      }
      sent = end;
      for (final listener in List.of(_listeners)) {
        listener(FileProgress(id, file.name, sent, total, last));
      }
    } while (sent < total);
    if (!head) _files.remove(id); // read whole: the host has it
    return true;
  }
}
