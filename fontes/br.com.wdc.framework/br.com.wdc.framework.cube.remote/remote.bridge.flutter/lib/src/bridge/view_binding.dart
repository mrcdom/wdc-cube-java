/// The key that marks a scope sent as a patch
/// (`docs/bridge-skeleton-protocol.md` §11).
const String scopePatchKey = '~';

/// Holds the scope of a single remote view: its [values]
/// mirror the JSON map pushed by the server.
class ViewBinding {
  static void noop() {}

  final String vsid;
  final Map<String, dynamic> _values = {};

  /// Callback to trigger UI rebuild (set by the widget layer).
  void Function() forceUpdate = noop;

  ViewBinding(this.vsid);

  Map<String, dynamic> get values => _values;

  /// Replaces all values with [newValues] — the whole scope, as the host
  /// sent it — and notifies listeners.
  void setValues(Map<String, dynamic> newValues) {
    _values.clear();
    _values.addAll(newValues);
    _values.remove(scopePatchKey);
    forceUpdate();
  }

  /// Merges a patch of the scope (`"~": true`) and notifies listeners: each
  /// field it carries replaces the one before, a `null` removes it, and the
  /// fields it does not carry stay.
  void mergeValues(Map<String, dynamic> patch) {
    patch.forEach((key, value) {
      if (key == scopePatchKey) return;
      if (value == null) {
        _values.remove(key);
      } else {
        _values[key] = value;
      }
    });
    forceUpdate();
  }

  /// Sets a single field and notifies listeners (partial update).
  void patchField(String key, dynamic value) {
    _values[key] = value;
    forceUpdate();
  }

  /// Removes a single field and notifies listeners.
  void removeField(String key) {
    _values.remove(key);
    forceUpdate();
  }

  // Convenience typed accessors.
  String? getString(String key) => _values[key] as String?;
  int getInt(String key) => (_values[key] as num?)?.toInt() ?? 0;
  bool getBool(String key) => (_values[key] as bool?) ?? false;
  dynamic operator [](String key) => _values[key];
}
