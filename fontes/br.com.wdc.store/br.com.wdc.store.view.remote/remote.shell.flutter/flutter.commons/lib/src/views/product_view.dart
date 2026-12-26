import 'package:file_picker/file_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../design_tokens.dart';
import '../generated/contract/presenter/restricted/products/product_scope.dart';
import '../generated/messages.dart' show MessageKeys;
import '../i18n.dart';
import '../utils/format_utils.dart';
import '../utils/url_utils.dart';
import '../widgets/error_banner.dart';
import '../widgets/html_text.dart';
import '../widgets/page_card.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

/// ProductView — single product detail with add-to-cart.
class ProductView extends BaseView {
  const ProductView({super.key, required super.vsid});

  static const viewId = ProductEmitter.classId;

  @override
  State<ProductView> createState() => _ProductViewState();
}

class _ProductViewState extends BaseViewState<ProductView> {
  late final send = ProductEmitter(this);

  int _localQuantity = 1;
  int? _lastProductId;
  final _priceController = TextEditingController();

  @override
  void dispose() {
    _priceController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final state = ProductState(scope);
    final product = state.product;
    final name = product?.name ?? '';
    final description = product?.description ?? '';
    final price = product?.price ?? 0.0;
    final productId = product?.id;
    final priceEditable = state.priceEditable ?? false;
    final imageEditable = state.imageEditable ?? false;
    final imageProgress = state.imageProgress;
    // the image's address stays the same when it is replaced: ?v= makes it another, fetched again
    final imageVersion = state.imageVersion ?? 0;
    final message = StoreI18n.error(state.error?.json);
    final errorMessage = message.isEmpty ? null : message;

    // Re-sync quantity when product changes
    if (productId != _lastProductId) {
      _lastProductId = productId;
      _localQuantity = 1;
    }

    return PageCard(
      useCardDecoration: false,
      children: [
        // Title
        Text(
          name,
          style: const TextStyle(fontSize: 24, fontWeight: FontWeight.w700),
        ),
        const Divider(color: appAccent, thickness: 2),
        const SizedBox(height: 16),
        // Description card
        if (description.isNotEmpty)
          Container(
            padding: const EdgeInsets.all(20),
            margin: const EdgeInsets.only(bottom: 20),
            decoration: BoxDecoration(
              color: appSurface,
              borderRadius: BorderRadius.circular(radiusLg),
              border: Border.all(color: appBorder),
            ),
            child: HtmlText(html: description),
          ),
        // Price + Image
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.center,
          children: [
            // Price + quantity
            Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 8,
                  ),
                  decoration: BoxDecoration(
                    color: appAccentLight,
                    borderRadius: BorderRadius.circular(radiusSm),
                  ),
                  child: Text(
                    formatCurrency(price),
                    style: const TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.w800,
                      color: appAccent,
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(
                      StoreI18n.text(MessageKeys.cartQuantity),
                      style: const TextStyle(fontSize: 14, color: appTextSecondary),
                    ),
                    const SizedBox(width: 10),
                    IconButton(
                      icon: const Icon(Icons.remove, size: 18),
                      onPressed: _localQuantity > 1 ? _emitDecrement : null,
                    ),
                    Text(
                      '$_localQuantity',
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    IconButton(
                      icon: const Icon(Icons.add, size: 18),
                      onPressed: _emitIncrement,
                    ),
                  ],
                ),
                // New price + Change price, for whoever may change it
                if (priceEditable) ...[
                  const SizedBox(height: 12),
                  Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      SizedBox(
                        width: 120,
                        child: TextField(
                          controller: _priceController,
                          keyboardType: const TextInputType.numberWithOptions(
                            decimal: true,
                          ),
                          decoration: InputDecoration(
                            hintText: StoreI18n.text(MessageKeys.productNewPrice),
                            border: const OutlineInputBorder(),
                            isDense: true,
                          ),
                          onSubmitted: (_) => _emitChangePrice(),
                        ),
                      ),
                      const SizedBox(width: 8),
                      OutlinedButton(
                        onPressed: _emitChangePrice,
                        child: Text(
                          StoreI18n.text(MessageKeys.productChangePrice),
                        ),
                      ),
                    ],
                  ),
                ],
              ],
            ),
            const SizedBox(width: 16),
            // Image: up to 200 px, smaller when the screen is too narrow for it next to the price
            Flexible(
              child: ConstrainedBox(
                constraints: const BoxConstraints(
                  maxWidth: 200,
                  maxHeight: 200,
                ),
                child: Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(radiusSm),
                    gradient: imageGradient,
                  ),
                  child: AspectRatio(
                    aspectRatio: 1,
                    child: productId != null
                        ? Image.network(
                            resolveAssetUrl(imageVersion > 0
                                ? './image/product/$productId.png?v=$imageVersion'
                                : './image/product/$productId.png'),
                            fit: BoxFit.contain,
                            errorBuilder: (_, __, ___) =>
                                imageErrorPlaceholder(),
                          )
                        : imageErrorPlaceholder(),
                  ),
                ),
              ),
            ),
          ],
        ),
        if (imageProgress != null) ...[
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerRight,
            child: Text(
              StoreI18n.message(imageProgress.json),
              key: const Key('product-image-progress'),
              style: const TextStyle(fontSize: 14, color: appTextSecondary),
            ),
          ),
        ] else if (imageEditable) ...[
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerRight,
            child: TextButton.icon(
              key: const Key('product-change-image'),
              onPressed: _emitChangeImage,
              icon: const Icon(Icons.image_outlined, size: 18),
              label: Text(StoreI18n.text(MessageKeys.productChangeImage)),
            ),
          ),
        ],
        const SizedBox(height: 24),
        // Actions
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            TextButton.icon(
              onPressed: _emitGoHome,
              icon: const Icon(Icons.arrow_back, size: 18),
              label: Text(StoreI18n.text(MessageKeys.productBack)),
            ),
            const SizedBox(width: 12),
            FilledButton.icon(
              onPressed: _emitAddToCart,
              style: accentButtonStyle,
              icon: const Icon(Icons.add_shopping_cart, size: 18),
              label: Text(StoreI18n.text(MessageKeys.productAddToCart)),
            ),
          ],
        ),
        // Error
        if (errorMessage != null) ...[
          const SizedBox(height: 16),
          ErrorBanner(message: errorMessage),
        ],
      ],
    );
  }

  void _emitIncrement() {
    setState(() => _localQuantity++);
  }

  void _emitDecrement() {
    if (_localQuantity > 1) {
      setState(() => _localQuantity--);
    }
  }

  void _emitAddToCart() {
    send.onAddToCart(_localQuantity);
  }

  void _emitChangePrice() {
    send.onChangePrice(_priceController.text);
  }

  /// The user picks a PNG or a JPEG; its bytes stay here until the host asks.
  Future<void> _emitChangeImage() async {
    final picked = await FilePicker.platform.pickFiles(
      type: FileType.custom,
      allowedExtensions: const ['png', 'jpg', 'jpeg'],
      withData: true,
    );
    final file = picked?.files.single;
    final bytes = file?.bytes;
    if (file == null || bytes == null || !mounted) return;
    final lower = file.name.toLowerCase();
    final type = lower.endsWith('.png') ? 'image/png' : 'image/jpeg';
    send.onChangeImage(BytesClientFile(file.name, bytes, type: type));
  }

  void _emitGoHome() {
    send.onOpenProducts();
  }
}
