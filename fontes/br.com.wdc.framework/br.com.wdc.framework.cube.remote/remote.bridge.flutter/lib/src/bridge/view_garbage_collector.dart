import 'constants.dart';
import 'scope_coordinator.dart';

/// Drops the bindings of the views the server let go of. The server says
/// which it released (`releasedViews`, in any message) and, once after a
/// reconnection or in the answer that starts a session made again, which it
/// still has (`activeViews`). A view on screen when it is released is dropped
/// as soon as it leaves the screen; one the server sends again (a session made
/// anew hands out the ids of the one before) is alive, whatever the server
/// said before.
class ViewGarbageCollector {
  final ScopeCoordinator app;

  /// The views on screen now.
  final Set<String> _mountedViews = {};

  /// The views the server let go of that were still on screen: dropped when
  /// they leave it.
  final Set<String> _releasedByServer = {};

  ViewGarbageCollector(this.app);

  /// The view is on screen.
  void mount(String vsid) {
    _mountedViews.add(vsid);
  }

  /// The view left the screen: dropped now if the server let go of it
  /// meanwhile.
  void unmount(String vsid) {
    _mountedViews.remove(vsid);
    if (_releasedByServer.remove(vsid)) {
      app.viewMap.remove(vsid);
    }
  }

  /// The server let go of these views (`releasedViews`): each one is dropped
  /// now, or as soon as it leaves the screen.
  void released(Iterable<dynamic> vsids) {
    for (final vsid in vsids) {
      if (vsid is! String) continue;
      if (_mountedViews.contains(vsid)) {
        _releasedByServer.add(vsid);
      } else {
        app.viewMap.remove(vsid);
      }
    }
  }

  /// The views the server still has (`activeViews`). A view it does not list
  /// was released while the socket was down, its `releasedViews` lost with
  /// that socket, or belonged to the session before the one made again: it is
  /// released now.
  void active(List<dynamic> vsids) {
    final alive = vsids.whereType<String>().toSet();
    released(
      app.viewMap.keys
          .where((vsid) => vsid != browserVsid && !alive.contains(vsid))
          .toList(),
    );
  }

  /// The server sent this view: it is alive, whatever it said before.
  void sent(String vsid) {
    _releasedByServer.remove(vsid);
  }
}
