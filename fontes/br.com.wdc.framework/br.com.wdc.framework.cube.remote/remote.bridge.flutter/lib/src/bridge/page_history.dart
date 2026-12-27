/// The browser's history of the page: where its address is shown, and where
/// the user goes Back and Forward. Only the web has one; the shell gives the
/// bridge its implementation over `window.history`.
abstract class PageHistory {
  /// The address the page is at: its hash, without `#` (empty when none).
  String get address;

  /// Shows [address] as a new entry of the history; the entry keeps, in its
  /// state, the addresses of the entries before it ([trail]): those the entry
  /// it was made from kept, and that entry's, the last 32.
  void push(String address);

  /// Shows [address] in the place of the entry the browser is at, its state
  /// kept.
  void replace(String address);

  /// The addresses of the entries before the current one, the first to the
  /// last, as [push] kept them.
  List<String> get trail;

  /// One entry back (`history.back()`); [listen] hears it as a Back.
  void back();

  /// That many entries forward, back when negative (`history.go`); [listen]
  /// hears it as a Back or Forward.
  void go(int delta);

  /// Calls [onPop] with the address of the entry the user went to, Back or
  /// Forward; returns what stops listening.
  void Function() listen(void Function(String address) onPop);
}
