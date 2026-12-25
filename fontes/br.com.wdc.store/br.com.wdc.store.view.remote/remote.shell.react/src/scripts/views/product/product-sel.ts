/**
 * CSS selectors of the product (detail) module.
 * Imported by ProductView.tsx — do not reference product.scss directly from the views.
 */
import GlobalSel from "@root/global-sel"

import "./product.scss"

const ProductSel = {
  ...GlobalSel,

  // :: Product detail

  title: "wdc-product__title",
  divider: "wdc-product__divider",
  descCard: "wdc-product__desc-card",
  descText: "wdc-product__desc-text",
  priceImageRow: "wdc-product__price-image-row",
  priceCol: "wdc-product__price-col",
  priceBadge: "wdc-product__price-badge",
  qtyRow: "wdc-product__qty-row",
  priceEditRow: "wdc-product__price-edit-row",
  priceField: "wdc-product__price-field",
  qtyLabel: "wdc-product__qty-label",
  qtyValue: "wdc-product__qty-value",
  imageBox: "wdc-product__image-box",
  image: "wdc-product__image",
  imageChange: "wdc-product__image-change",
  imageChangeLabel: "wdc-product__image-change-label",
  imageProgress: "wdc-product__image-progress",
  actionsRow: "wdc-product__actions-row",
} as const

export default ProductSel
