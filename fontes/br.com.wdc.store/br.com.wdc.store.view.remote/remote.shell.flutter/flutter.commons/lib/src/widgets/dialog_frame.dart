import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../design_tokens.dart';
import '../generated/store_tokens.dart';

/// A dialog over the content: the barrier, the centered card with its title, message and buttons. Closing it any other
/// way than a button (Escape, a tap on the barrier, Back) calls [onDismiss].
class DialogFrame extends StatelessWidget {
  /// The accent: the card's top edge and the icon.
  final Color accent;

  /// Behind the icon.
  final Color accentBackground;
  final IconData icon;
  final String title;
  final String message;

  /// The buttons, in their order.
  final List<Widget> actions;
  final VoidCallback onDismiss;

  const DialogFrame({
    super.key,
    required this.accent,
    required this.accentBackground,
    required this.icon,
    required this.title,
    required this.message,
    required this.actions,
    required this.onDismiss,
  });

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) onDismiss();
      },
      child: CallbackShortcuts(
        bindings: {const SingleActivator(LogicalKeyboardKey.escape): onDismiss},
        child: Focus(
          autofocus: true,
          child: Stack(
            children: [
              Positioned.fill(
                child: ModalBarrier(color: StoreTokens.text.withValues(alpha: 0.45), onDismiss: onDismiss),
              ),
              Center(
                child: Padding(
                  padding: const EdgeInsets.all(StoreTokens.spaceMd),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 420),
                    child: Semantics(
                      scopesRoute: true,
                      namesRoute: true,
                      explicitChildNodes: true,
                      label: title,
                      child: Material(
                        color: appSurface,
                        elevation: 8,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(radiusLg),
                          side: const BorderSide(color: appBorder),
                        ),
                        clipBehavior: Clip.antiAlias,
                        child: Container(
                          decoration: BoxDecoration(
                            border: Border(top: BorderSide(color: accent, width: 4)),
                          ),
                          padding: const EdgeInsets.all(StoreTokens.spaceXl),
                          child: Column(
                            mainAxisSize: MainAxisSize.min,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Row(
                                children: [
                                  Container(
                                    width: 40,
                                    height: 40,
                                    decoration: BoxDecoration(
                                      color: accentBackground,
                                      borderRadius: BorderRadius.circular(radiusSm),
                                    ),
                                    child: Icon(icon, color: accent, size: 22),
                                  ),
                                  const SizedBox(width: StoreTokens.spaceSm),
                                  Expanded(
                                    child: Text(
                                      title,
                                      style: const TextStyle(
                                        fontSize: StoreTokens.fontSizeLg,
                                        fontWeight: StoreTokens.fontWeightBold,
                                        color: appText,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: StoreTokens.spaceMd),
                              Text(
                                message,
                                style: const TextStyle(fontSize: StoreTokens.fontSizeSm, height: 1.6, color: appText),
                              ),
                              const SizedBox(height: StoreTokens.spaceXl),
                              Row(
                                mainAxisAlignment: MainAxisAlignment.end,
                                children: [
                                  for (var i = 0; i < actions.length; i++) ...[
                                    if (i > 0) const SizedBox(width: StoreTokens.spaceXs),
                                    actions[i],
                                  ],
                                ],
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
