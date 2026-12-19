import 'package:material_ui/material_ui.dart';

import '../design_tokens.dart';
import '../generated/contract/presenter/restricted/cart/cart_scope.dart';
import '../utils/format_utils.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

/// CartItemView — a row of the cart: a view of its own, whose actions are the
/// row's (no product id goes back).
class CartItemView extends BaseView {
  const CartItemView({super.key, required super.vsid});

  static const viewId = CartItemEmitter.classId;

  @override
  State<CartItemView> createState() => _CartItemViewState();
}

class _CartItemViewState extends BaseViewState<CartItemView> {
  late final send = CartItemEmitter(this);

  @override
  Widget build(BuildContext context) {
    final state = CartItemState(scope);
    final name = state.name ?? '';
    final price = state.price ?? 0.0;
    final quantity = state.quantity ?? 0;
    final subtotal = price * quantity;

    return Container(
      padding: const EdgeInsets.symmetric(vertical: 12),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: appBorder)),
      ),
      child: Row(
        children: [
          Expanded(child: Text(name, style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w500))),
          IconButton(
            icon: const Icon(Icons.remove, size: 16),
            onPressed: quantity > 1 ? () => _emitModifyQuantity(quantity - 1) : null,
            constraints: const BoxConstraints(minWidth: 28, minHeight: 28),
            padding: EdgeInsets.zero,
          ),
          Text('$quantity', style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w700)),
          IconButton(
            icon: const Icon(Icons.add, size: 16),
            onPressed: () => _emitModifyQuantity(quantity + 1),
            constraints: const BoxConstraints(minWidth: 28, minHeight: 28),
            padding: EdgeInsets.zero,
          ),
          const SizedBox(width: 4),
          Text(formatCurrency(subtotal),
              style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w700, color: appAccent)),
          IconButton(
            icon: const Icon(Icons.close, size: 16, color: appDanger),
            onPressed: _emitRemove,
            constraints: const BoxConstraints(minWidth: 28, minHeight: 28),
            padding: EdgeInsets.zero,
          ),
        ],
      ),
    );
  }

  void _emitModifyQuantity(int quantity) {
    send.onModifyQuantity(quantity);
  }

  void _emitRemove() => send.onRemove();
}
