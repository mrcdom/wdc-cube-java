import React from "react"
import clsx from "clsx"
import { type ViewProps } from "@root/bridge"
import { BaseViewClass } from "@root/utils/ViewUtils"
import { ActionButton } from "@root/swc"
import * as NumberUtils from "@root/utils/NumberUtils"
import Sel from "./cart-sel"
import { CartItemEmitter, type CartItemState } from "@root/generated/contract/presenter/restricted/cart/CartScope"

// :: View

/** A row of the cart: a view of its own, whose actions are the row's — no product id goes back. */
class CartItemViewClass extends BaseViewClass<ViewProps, CartItemState> {
  readonly send = new CartItemEmitter(this)

  override render() {
    const { scope } = this
    const price = scope.price ?? 0
    const quantity = scope.quantity ?? 0
    const subtotal = NumberUtils.formatCurrency(price * quantity)
    return (
      <div className={Sel.itemRow}>
        <span className={Sel.itemName}>{scope.name}</span>
        <div className={Sel.stepperRow}>
          <ActionButton quiet size="s" ref={this.decrementBtnRef}>
            <span className={clsx("bi bi-dash", Sel.stepperIcon)}></span>
          </ActionButton>
          <span className={Sel.stepperValue}>{quantity}</span>
          <ActionButton quiet size="s" ref={this.incrementBtnRef}>
            <span className={clsx("bi bi-plus", Sel.stepperIcon)}></span>
          </ActionButton>
        </div>
        <span className={Sel.itemSubtotal}>{subtotal}</span>
        <ActionButton quiet size="s" ref={this.removeBtnRef}>
          <span className={clsx("bi bi-x-lg", Sel.removeIcon)}></span>
        </ActionButton>
      </div>
    )
  }

  // :: Refs

  readonly decrementBtnRef = (el: HTMLElement | null) => {
    if (el) el.onclick = () => this.emitModifyQuantity((this.scope.quantity ?? 0) - 1)
  }

  readonly incrementBtnRef = (el: HTMLElement | null) => {
    if (el) el.onclick = () => this.emitModifyQuantity((this.scope.quantity ?? 0) + 1)
  }

  readonly removeBtnRef = (el: HTMLElement | null) => {
    if (el) el.onclick = this.emitRemove
  }

  // :: Emissors

  readonly emitModifyQuantity = (quantity: number) => {
    this.send.onModifyQuantity(quantity)
  }

  readonly emitRemove = () => {
    this.send.onRemove()
  }
}

export default BaseViewClass.FC(CartItemViewClass, CartItemEmitter.CLASS_ID)
