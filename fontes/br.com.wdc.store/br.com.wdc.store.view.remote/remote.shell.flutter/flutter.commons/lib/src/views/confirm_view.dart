import 'package:material_ui/material_ui.dart';

import '../design_tokens.dart';
import '../generated/contract/br/com/wdc/framework/cube/confirm_scope.dart';
import '../generated/messages.dart' show MessageKeys;
import '../i18n.dart';
import '../widgets/dialog_frame.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

/// ConfirmView — a question answered yes or no, over the content; closed any other way, the answer is no.
class ConfirmView extends BaseView {
  const ConfirmView({super.key, required super.vsid});

  static const viewId = ConfirmEmitter.classId;

  @override
  State<ConfirmView> createState() => _ConfirmViewState();
}

class _ConfirmViewState extends BaseViewState<ConfirmView> {
  late final send = ConfirmEmitter(this);

  @override
  Widget build(BuildContext context) {
    final state = ConfirmState(scope);
    final title = state.title;
    return DialogFrame(
      accent: appAccent,
      accentBackground: appAccentLight,
      icon: Icons.help_outline,
      title: title != null ? StoreI18n.message(title.json) : StoreI18n.text(MessageKeys.dialogConfirmTitle),
      message: StoreI18n.message(state.message?.json),
      onDismiss: _emitNo,
      actions: [
        OutlinedButton(
          key: const ValueKey('dialog-no'),
          onPressed: _emitNo,
          child: Text(StoreI18n.text(MessageKeys.dialogNo)),
        ),
        FilledButton(
          key: const ValueKey('dialog-yes'),
          onPressed: _emitYes,
          style: accentButtonStyle,
          child: Text(StoreI18n.text(MessageKeys.dialogYes)),
        ),
      ],
    );
  }

  void _emitYes() {
    send.onYes();
  }

  void _emitNo() {
    send.onNo();
  }
}
