import React from "react"
import clsx from "clsx"
import bridge, { type ViewProps, BaseViewClass } from "@root/bridge"
import { Button, ActionButton, Divider, Textfield } from "@root/swc"
import * as NumberUtils from "@root/utils/NumberUtils"
import * as EndpointUtils from "@root/utils/EndpointUtils"
import Sel from "./product-sel"
import { t, tm } from "@root/utils/I18n"
import { ProductEmitter, type ProductState } from "@root/generated/contract/presenter/restricted/products/ProductScope"
import type { ProductInfo } from "@root/generated/contract/presenter/restricted/products/structs/ProductInfo"

// :: Types

const DefaultProduct: ProductInfo = {
  id: -1,
  name: "",
  description: "",
  price: 0,
}

// :: View

/** The scope as the server sends it, and the quantity the user picks, kept on it by this view. */
type ProductViewState = ProductState & { quantity?: number }

export default class ProductView extends BaseViewClass<ProductEmitter, ProductViewState> {
  // :: Renderes

  override render({ className }: ViewProps) {
    const { scope } = this
    const quantity = (scope.quantity = scope.quantity ?? 1)
    const product = scope.product ?? DefaultProduct

    return (
      <div className={clsx(Sel.pageScrollRoot, className)}>
        <div className={Sel.pageWrapper}>
          {/* Product title */}
          <h5 className={Sel.title}>{product.name}</h5>
          <Divider size="s" className={Sel.divider}></Divider>

          {/* Description card */}
          <div className={Sel.descCard}>
            <div className={Sel.descText} dangerouslySetInnerHTML={{ __html: product.description ?? "" }} />
          </div>

          {/* Price + Image row */}
          <div className={Sel.priceImageRow}>
            <div className={Sel.priceCol}>
              <span className={Sel.priceBadge}>{NumberUtils.formatCurrency(product.price)}</span>
              <div className={Sel.qtyRow}>
                <span className={Sel.qtyLabel}>{t("cart.quantity")}</span>
                <ActionButton quiet size="s" onClick={this.emitDecrement}>
                  <i className="bi bi-dash"></i>
                </ActionButton>
                <span className={Sel.qtyValue}>{quantity}</span>
                <ActionButton quiet size="s" onClick={this.emitIncrement}>
                  <i className="bi bi-plus"></i>
                </ActionButton>
              </div>
              {scope.priceEditable && (
                <div className={Sel.priceEditRow}>
                  <Textfield
                    id="product-new-price"
                    type="text"
                    placeholder={t("product.newPrice")}
                    className={Sel.priceField}
                    ref={this.priceFieldRef}
                  ></Textfield>
                  <Button id="product-change-price" variant="secondary" size="m" onClick={this.emitChangePrice}>
                    {t("product.changePrice")}
                  </Button>
                </div>
              )}
            </div>
            <div className={Sel.imageBox}>
              <img
                className={Sel.image}
                src={EndpointUtils.productImagePath(product.id, scope.imageVersion)}
                alt={product.name}
              />
              {scope.imageProgress ? (
                <span id="product-image-progress" className={Sel.imageProgress}>
                  {tm(scope.imageProgress)}
                </span>
              ) : (
                scope.imageEditable && (
                  <label className={Sel.imageChange}>
                    <input
                      id="product-change-image"
                      type="file"
                      accept="image/png,image/jpeg"
                      hidden
                      onChange={this.emitChangeImage}
                    />
                    <span className={Sel.imageChangeLabel}>
                      <i className={clsx("bi bi-image", Sel.mr4)}></i>
                      {t("product.changeImage")}
                    </span>
                  </label>
                )
              )}
            </div>
          </div>

          {/* Actions */}
          <div className={Sel.actionsRow}>
            <ActionButton quiet onClick={this.emitGoHome}>
              <i className={clsx("bi bi-arrow-left", Sel.mr4)}></i>
              {t("product.back")}
            </ActionButton>
            <Button variant="accent" size="l" onClick={this.emitAddToCart}>
              <i className={clsx("bi bi-bag-plus", Sel.mr4)}></i>
              {t("product.addToCart")}
            </Button>
          </div>

          {/* Error */}
          {scope.error && (
            <div className={clsx(Sel.alertError, Sel.mt16)}>
              <span className={Sel.alertErrorIcon}>
                <i className="bi bi-exclamation-circle"></i>
              </span>
              <span className={Sel.alertErrorText}>{tm(scope.error.message)}</span>
            </div>
          )}
        </div>
      </div>
    )
  }

  // :: Emissors

  readonly emitAddToCart = () => {
    const { scope } = this
    this.send.onAddToCart(scope.quantity ?? 1)
  }

  private priceField: HTMLElement | null = null

  readonly priceFieldRef = (el: HTMLElement | null) => {
    this.priceField = el
  }

  readonly emitChangePrice = () => {
    const typed = (this.priceField as HTMLInputElement | null)?.value ?? ""
    this.send.onChangePrice(typed)
  }

  readonly emitChangeImage = (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0]
    event.target.value = "" // the same file may be chosen again
    if (file) {
      this.send.onChangeImage(file)
    }
  }

  readonly emitGoHome = () => {
    this.send.onOpenProducts()
  }

  readonly emitIncrement = () => {
    const { vsid, scope } = this
    scope.quantity = (scope.quantity ?? 1) + 1
    bridge.setFormField(vsid, "quantity", scope.quantity)
    this.forceUpdate()
  }

  readonly emitDecrement = () => {
    const { vsid, scope } = this
    const cur = scope.quantity ?? 1
    if (cur > 1) {
      scope.quantity = cur - 1
      bridge.setFormField(vsid, "quantity", scope.quantity)
      this.forceUpdate()
    }
  }
}
