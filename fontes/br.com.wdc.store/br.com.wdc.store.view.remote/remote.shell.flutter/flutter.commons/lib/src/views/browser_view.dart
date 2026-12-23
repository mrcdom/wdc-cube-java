import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:material_ui/material_ui.dart';

import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';
import '../design_tokens.dart';
import '../generated/messages.dart' show MessageKeys;
import '../i18n.dart';
import '../generated/store_tokens.dart';
import '../widgets/status_banner.dart';

/// The top-level browser view that manages WebSocket lifecycle,
/// connection errors, alerts, and delegates to the root content view.
class BrowserView extends BaseView {
  const BrowserView({super.key}) : super(vsid: browserVsid);

  static const viewId = '7b32e816a191';

  @override
  State<BrowserView> createState() => _BrowserViewState();
}

class _BrowserViewState extends BaseViewState<BrowserView> {
  @override
  void initState() {
    super.initState();
    // What the bridge tells the user when it stops, in the user's language
    coordinator.outdatedText = StoreI18n.text(
      kIsWeb
          ? MessageKeys.connectionOutdatedPage
          : MessageKeys.connectionOutdatedApp,
    );
    coordinator.takenOverText = StoreI18n.text(
      kIsWeb
          ? MessageKeys.connectionReplacedPage
          : MessageKeys.connectionReplacedApp,
    );
    coordinator.insecureText = StoreI18n.text(
      MessageKeys.connectionInsecurePage,
    );
    WidgetsBinding.instance.addPostFrameCallback((_) {
      coordinator.onStart();
    });
  }

  @override
  void dispose() {
    coordinator.onStop();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final submitting = scope['submitting'] == true;
    final error = scope['error'] as Map<String, dynamic>?;
    final outdated = coordinator.isOutdated;
    // The alert on screen: drawn whenever the scope carrying it arrives, the same one shown again included
    final alert = scope['alertMessage'] as Map<String, dynamic>?;
    final alertId = (alert?['id'] as num?)?.toInt() ?? 0;
    final alertArgs =
        (alert?['args'] as List?)?.map((arg) => '$arg').toList() ??
        const <String>[];
    final contentViewId = scope['contentViewId'] as String?;

    return Column(
      children: [
        if (submitting) const LinearProgressIndicator(),
        if (alert != null && outdated)
          _StoppedAlert(
            message: alertArgs.isNotEmpty
                ? alertArgs[0]
                : StoreI18n.text(MessageKeys.errorUnexpected),
            onReload: coordinator.onReload != null ? _emitAlertOk : null,
          ),
        if (error != null && !outdated)
          _ConnectionAlert(error: error, onRetry: coordinator.connect),
        if (alert != null && !outdated)
          _AppAlert(code: alertId, args: alertArgs, onDismiss: _emitAlertOk),
        Expanded(child: _buildContent(contentViewId)),
      ],
    );
  }

  Widget _buildContent(String? contentViewId) {
    if (contentViewId != null) {
      return _createView(contentViewId);
    }
    return const Center(child: CircularProgressIndicator());
  }

  Widget _createView(String vsid) {
    return slot(vsid);
  }

  /// The alert's OK: the host takes the alert away; once the bridge stopped, the page reloads.
  void _emitAlertOk() {
    submit(browserAlertOk);
  }
}

// :: Internal - AppAlert

class _AppAlert extends StatelessWidget {
  final int code;
  final List<String> args;
  final VoidCallback? onDismiss;

  const _AppAlert({required this.code, required this.args, this.onDismiss});

  /// The host's alert of an unexpected error; its argument, when present, is the cause's message.
  static const _alertUnexpectedError = -1;

  @override
  Widget build(BuildContext context) {
    final first = args.isNotEmpty && args[0].isNotEmpty ? args[0] : null;
    final String message;
    if (code == _alertUnexpectedError) {
      message = first != null
          ? StoreI18n.text(MessageKeys.errorUnexpectedWithCause, {
              'cause': first,
            })
          : StoreI18n.text(MessageKeys.errorUnexpected);
    } else {
      // an application's own alert brings its text as its first argument
      message = first ?? StoreI18n.text(MessageKeys.errorUnexpected);
    }

    return Padding(
      padding: const EdgeInsets.all(16),
      child: StatusBanner(
        title: StoreI18n.text(MessageKeys.alertTitle),
        message: message,
        onDismiss: onDismiss,
        severity: StatusSeverity.error,
      ),
    );
  }
}

// :: Internal - StoppedAlert

/// The bridge stopped: the host refused its protocol version, or another tab, window or app instance took the
/// session over. Its alert brings the whole text, which the bridge made; its OK ([onReload]) reloads the page, where
/// the page can reload.
class _StoppedAlert extends StatelessWidget {
  final String message;
  final VoidCallback? onReload;

  const _StoppedAlert({required this.message, this.onReload});

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(16),
      child: StatusBanner(
        message: message,
        onDismiss: onReload,
        severity: StatusSeverity.warning,
      ),
    );
  }
}

// :: Internal - ConnectionAlert

class _ConnectionAlert extends StatelessWidget {
  final Map<String, dynamic> error;
  final VoidCallback onRetry;

  const _ConnectionAlert({required this.error, required this.onRetry});

  @override
  Widget build(BuildContext context) {
    final delay = (error['delay'] as num?)?.toInt() ?? 0;

    String timeText;
    bool showRetry = false;
    if (delay > 0) {
      var seconds = delay ~/ 1000;
      var minutes = 0;
      if (seconds > 60) {
        minutes = seconds ~/ 60;
        seconds = seconds - minutes * 60;
      }
      timeText = minutes > 0
          ? StoreI18n.text(MessageKeys.connectionReconnectingInMinutes, {
              'minutes': '$minutes',
              'seconds': '$seconds',
            })
          : StoreI18n.text(MessageKeys.connectionReconnectingInSeconds, {
              'seconds': '$seconds',
            });
      showRetry = true;
    } else {
      timeText = StoreI18n.text(MessageKeys.connectionReconnectingNow);
    }

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
      decoration: BoxDecoration(
        color: StoreTokens.errorBackground,
        borderRadius: const BorderRadius.only(
          bottomLeft: Radius.circular(radiusSm),
          bottomRight: Radius.circular(radiusSm),
        ),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Text(
            '${StoreI18n.text(MessageKeys.connectionNotConnected)} ',
            style: const TextStyle(
              fontWeight: FontWeight.bold,
              color: StoreTokens.errorText,
              fontSize: 13,
            ),
          ),
          Text(
            timeText,
            style: const TextStyle(color: StoreTokens.errorText, fontSize: 13),
          ),
          if (showRetry)
            Padding(
              padding: const EdgeInsets.only(left: 8),
              child: GestureDetector(
                onTap: onRetry,
                child: Text(
                  StoreI18n.text(MessageKeys.connectionRetryNow),
                  style: const TextStyle(
                    color: appAccent,
                    decoration: TextDecoration.underline,
                    fontSize: 13,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}
