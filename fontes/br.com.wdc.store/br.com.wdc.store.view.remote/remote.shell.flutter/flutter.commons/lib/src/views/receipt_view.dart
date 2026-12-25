import 'package:material_ui/material_ui.dart';
import 'package:url_launcher/url_launcher.dart';

import '../design_tokens.dart';
import '../generated/contract/presenter/restricted/receipt/receipt_scope.dart';
import '../generated/messages.dart' show MessageKeys;
import '../i18n.dart';
import '../utils/format_utils.dart';
import '../widgets/page_card.dart';
import '../widgets/status_banner.dart';
import '../widgets/view_header.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

/// ReceiptView — purchase receipt display.
class ReceiptView extends BaseView {
  const ReceiptView({super.key, required super.vsid});

  static const viewId = ReceiptEmitter.classId;

  @override
  State<ReceiptView> createState() => _ReceiptViewState();
}

class _ReceiptViewState extends BaseViewState<ReceiptView> {
  late final send = ReceiptEmitter(this);

  /// The downloads already opened: each is opened once.
  final Set<String> _opened = {};

  @override
  Widget build(BuildContext context) {
    final state = ReceiptState(scope);
    final receipt = state.receipt;
    final notifySuccess = state.notifySuccess == true;
    final items = receipt?.items ?? [];
    final total = receipt?.total ?? 0.0;
    final dateMillis = receipt?.date ?? 0;
    _openDownload(downloadUrl(state.download?.json));

    const monoStyle = TextStyle(fontFamily: 'Courier New', fontSize: 13);
    const monoSmall = TextStyle(fontFamily: 'Courier New', fontSize: 12);
    const monoBold = TextStyle(fontFamily: 'Courier New', fontSize: 13, fontWeight: FontWeight.w700);

    return PageCard(
      useCardDecoration: false,
      children: [
                // Success alert
                if (notifySuccess)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 16),
                    child: StatusBanner(
                      message: StoreI18n.text(MessageKeys.receiptCompleted),
                      severity: StatusSeverity.success,
                    ),
                  ),
                // Receipt card
                Container(
                  padding: const EdgeInsets.all(28),
                  decoration: cardDecoration,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      // Header
                      ViewHeader(
                        icon: Icons.receipt_long,
                        title: StoreI18n.text(MessageKeys.receiptTitle),
                        subtitle: StoreI18n.text(MessageKeys.appName),
                      ),
                      const SizedBox(height: 20),
                      // Receipt body (gray bg)
                      Container(
                        padding: const EdgeInsets.all(20),
                        decoration: BoxDecoration(
                          color: appBg,
                          border: Border.all(color: appBorder),
                          borderRadius: BorderRadius.circular(radiusSm),
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            // Date row
                            Container(
                              padding: const EdgeInsets.only(bottom: 10),
                              decoration: const BoxDecoration(
                                border: Border(bottom: BorderSide(color: appBorder)),
                              ),
                              child: Row(
                                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                children: [
                                  Text(StoreI18n.text(MessageKeys.receiptDate), style: monoSmall.copyWith(color: appTextSecondary)),
                                  Text(formatDateTime(dateMillis), style: monoBold),
                                ],
                              ),
                            ),
                            const SizedBox(height: 10),
                            // Table header
                            Container(
                              padding: const EdgeInsets.only(bottom: 6),
                              decoration: const BoxDecoration(
                                border: Border(bottom: BorderSide(color: appBorder)),
                              ),
                              child: Row(
                                children: [
                                  Expanded(child: Text(StoreI18n.text(MessageKeys.receiptItem), style: monoSmall.copyWith(fontWeight: FontWeight.w700, color: appTextSecondary, letterSpacing: 0.5))),
                                  SizedBox(width: 80, child: Text(StoreI18n.text(MessageKeys.receiptQuantity), textAlign: TextAlign.center, style: monoSmall.copyWith(fontWeight: FontWeight.w700, color: appTextSecondary, letterSpacing: 0.5))),
                                  SizedBox(width: 100, child: Text(StoreI18n.text(MessageKeys.receiptPrice), textAlign: TextAlign.end, style: monoSmall.copyWith(fontWeight: FontWeight.w700, color: appTextSecondary, letterSpacing: 0.5))),
                                ],
                              ),
                            ),
                            // Items
                            ...items.map((item) {
                              final desc = item.description ?? '';
                              final qty = item.quantity;
                              final value = item.value;
                              return Container(
                                padding: const EdgeInsets.symmetric(vertical: 6),
                                decoration: const BoxDecoration(
                                  border: Border(bottom: BorderSide(color: appBorder)),
                                ),
                                child: Row(
                                  children: [
                                    Expanded(child: Text(desc, style: monoStyle)),
                                    SizedBox(width: 80, child: Text('$qty', textAlign: TextAlign.center, style: monoStyle.copyWith(color: appTextSecondary))),
                                    SizedBox(width: 100, child: Text(formatCurrency(value), textAlign: TextAlign.end, style: monoBold)),
                                  ],
                                ),
                              );
                            }),
                            // Total
                            Container(
                              margin: const EdgeInsets.only(top: 12),
                              padding: const EdgeInsets.only(top: 12),
                              decoration: const BoxDecoration(
                                border: Border(top: BorderSide(color: appAccent, width: 2)),
                              ),
                              child: Row(
                                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                children: [
                                  Text(StoreI18n.text(MessageKeys.receiptTotal), style: const TextStyle(fontFamily: 'Courier New', fontSize: 14, fontWeight: FontWeight.w700)),
                                  Text(formatCurrency(total),
                                      style: const TextStyle(fontFamily: 'Courier New', fontSize: 16, fontWeight: FontWeight.w800, color: appAccent)),
                                ],
                              ),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 20),
                      // Back and download buttons
                      Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: [
                          TextButton.icon(
                            onPressed: _emitOpenProducts,
                            icon: const Icon(Icons.arrow_back, size: 18),
                            label: Text(StoreI18n.text(MessageKeys.receiptBackToProducts)),
                          ),
                          TextButton.icon(
                            key: const Key('receipt-download'),
                            onPressed: _emitDownload,
                            icon: const Icon(Icons.download, size: 18),
                            label: Text(StoreI18n.text(MessageKeys.receiptDownload)),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
      ],
    );
  }

  /// Opens a download the host offers, once: the browser or the system saves it.
  void _openDownload(String? url) {
    if (url == null || !_opened.add(url)) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      launchUrl(Uri.parse(url), webOnlyWindowName: '_self');
    });
  }

  void _emitDownload() {
    send.onDownload();
  }

  void _emitOpenProducts() {
    send.onOpenProducts();
  }
}
