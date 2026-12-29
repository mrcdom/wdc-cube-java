import 'package:flutter/widgets.dart';

import '../bridge/client_files.dart';
import '../bridge/view_binding.dart';
import '../bridge/scope_coordinator.dart';

/// Base widget for views driven by the remote bridge.
///
/// Binds to a [ViewBinding] via [vsid] and rebuilds when the server
/// pushes a new scope.
abstract class BaseView extends StatefulWidget {
  final String vsid;

  const BaseView({super.key, required this.vsid});
}

/// Base state for [BaseView] widgets.
///
/// Subclasses override [build] and read the server scope from [scope].
abstract class BaseViewState<T extends BaseView> extends State<T> {
  late final ViewBinding viewBinding;

  ScopeCoordinator get coordinator => ScopeCoordinator.instance;

  Map<String, dynamic> get scope => viewBinding.values;

  @override
  void initState() {
    super.initState();
    viewBinding = coordinator.viewMap[widget.vsid] ?? ViewBinding(widget.vsid);
    coordinator.viewMap[widget.vsid] = viewBinding;
    viewBinding.forceUpdate = _rebuild;
    coordinator.viewGarbageCollector.mount(widget.vsid);
  }

  @override
  void dispose() {
    coordinator.viewGarbageCollector.unmount(widget.vsid);
    if (viewBinding.forceUpdate == _rebuild) {
      viewBinding.forceUpdate = ViewBinding.noop;
    }
    super.dispose();
  }

  void _rebuild() {
    if (mounted) setState(() {});
  }

  /// Submits an action event to the server.
  void submit(int eventId) {
    coordinator.submit(widget.vsid, eventId);
  }

  /// Submits an event the view fires without the user (what it measured):
  /// the page does not show itself busy waiting for its answer.
  void submitSilent(int eventId) {
    coordinator.submitSilent(widget.vsid, eventId);
  }

  /// Sets a form field value before submitting.
  void setFormField(String fieldName, dynamic value) {
    coordinator.setFormField(widget.vsid, fieldName, value);
  }

  /// What the user typed in a field of the form (the generated emitters'
  /// writers call it): it goes in the form data and the view's scope holds
  /// it, so a view binds the field directly.
  void setField(String name, dynamic value) {
    coordinator.setField(widget.vsid, name, value);
  }

  /// Keeps the files the user chose and tells what an event sends of them
  /// (the generated emitters call it).
  List<Map<String, Object>> chooseFiles(List<ClientFile> files) =>
      coordinator.chooseFiles(files);

  /// The address of a download the scope carries (`{name, type, url}`);
  /// `null` for none.
  String? downloadUrl(Object? download) => coordinator.downloadUrl(download);

  /// Sets a form field that travels ciphered with the connection key (e.g.
  /// `p.password`).
  void setSecretFormField(String fieldName, String value) {
    coordinator.setSecretFormField(widget.vsid, fieldName, value);
  }

  /// Creates the widget for a child view slot.
  Widget slot(String viewId) {
    return coordinator.createViewWidget(viewId);
  }
}
