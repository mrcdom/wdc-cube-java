/// The browser's history of the page: where its address is shown, and where
/// the user goes Back and Forward. Only the web has one; the shell gives the
/// bridge its implementation over `window.history`.
abstract class PageHistory {
  /// The address the page is at: its hash, without `#` (empty when none).
  String get address;

  /// Shows [address] as a new entry of the history.
  void push(String address);

  /// Shows [address] in the place of the entry the browser is at.
  void replace(String address);

  /// Calls [onPop] with the address of the entry the user went to, Back or
  /// Forward; returns what stops listening.
  void Function() listen(void Function(String address) onPop);
}
