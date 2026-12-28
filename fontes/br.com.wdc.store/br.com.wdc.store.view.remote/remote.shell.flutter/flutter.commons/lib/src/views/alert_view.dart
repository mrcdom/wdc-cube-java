import 'package:material_ui/material_ui.dart';

import '../design_tokens.dart';
import '../generated/contract/br/com/wdc/framework/cube/alert_scope.dart';
import '../generated/contract/br/com/wdc/framework/cube/alert_severity.dart';
import '../generated/messages.dart' show MessageKeys;
import '../generated/store_tokens.dart';
import '../i18n.dart';
import '../widgets/dialog_frame.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

/// AlertView — a notice over the content, closed by its button or any other way.
class AlertView extends BaseView {
  const AlertView({super.key, required super.vsid});

  static const viewId = AlertEmitter.classId;

  @override
  State<AlertView> createState() => _AlertViewState();
}

class _AlertViewState extends BaseViewState<AlertView> {
  late final send = AlertEmitter(this);

  @override
  Widget build(BuildContext context) {
    final state = AlertState(scope);
    // How the severity reads: its accent, its icon and its own title
    final (accent, accentBackground, icon, ownTitle) = switch (state.severity) {
      AlertSeverity.success => (
        StoreTokens.success,
        StoreTokens.successBackground,
        Icons.check_circle_outline,
        MessageKeys.dialogAlertTitleSuccess,
      ),
      AlertSeverity.warning => (
        StoreTokens.warning,
        StoreTokens.warningBackground,
        Icons.warning_amber,
        MessageKeys.dialogAlertTitleWarning,
      ),
      AlertSeverity.error => (
        StoreTokens.error,
        StoreTokens.errorBackground,
        Icons.error_outline,
        MessageKeys.dialogAlertTitleError,
      ),
      _ => (
        appAccent,
        appAccentLight,
        Icons.info_outline,
        MessageKeys.dialogAlertTitleInfo,
      ),
    };
    final title = state.title;
    return DialogFrame(
      accent: accent,
      accentBackground: accentBackground,
      icon: icon,
      title: title != null
          ? StoreI18n.message(title.json)
          : StoreI18n.text(ownTitle),
      message: StoreI18n.message(state.message?.json),
      onDismiss: _emitClose,
      actions: [
        FilledButton(
          key: const ValueKey('dialog-close'),
          onPressed: _emitClose,
          style: accentButtonStyle,
          child: Text(StoreI18n.text(MessageKeys.dialogClose)),
        ),
      ],
    );
  }

  void _emitClose() {
    send.onClose();
  }
}
