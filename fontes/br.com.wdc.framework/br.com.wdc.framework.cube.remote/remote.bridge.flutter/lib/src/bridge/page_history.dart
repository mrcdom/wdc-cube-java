/// The browser's history of the page: where its address is shown, and where
/// the user goes Back and Forward. Only the web has one; the shell gives the
/// bridge its implementation over `window.history`.
abstract class PageHistory {
  /// The address the page is at: its hash, without `#` (empty when none).
  String get address;

  /// Shows [address] as a new entry of the history; the entry keeps, in its
  /// state, the address of the entry it was made from ([before]).
  void push(String address);

  /// Shows [address] in the place of the entry the browser is at, its state
  /// kept.
  void replace(String address);

  /// The address of the entry the current one was made from, as [push] kept
  /// it; null when none.
  String? get before;

  /// One entry back (`history.back()`); [listen] hears it as a Back.
  void back();

  /// Calls [onPop] with the address of the entry the user went to, Back or
  /// Forward; returns what stops listening.
  void Function() listen(void Function(String address) onPop);
}
