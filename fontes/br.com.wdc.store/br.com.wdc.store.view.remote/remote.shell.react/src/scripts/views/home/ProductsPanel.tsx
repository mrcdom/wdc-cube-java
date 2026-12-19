import React, { ReactNode } from "react"
import clsx from "clsx"
import { type ViewProps } from "@root/bridge"
import { BaseViewClass, BasePanelClass } from "@root/utils/ViewUtils"
import * as NumberUtils from "@root/utils/NumberUtils"
import * as EndpointUtils from "@root/utils/EndpointUtils"
import Sel from "./home-sel"
import * as Contract from "@root/generated/view-contract"

// :: View

class ProductPanelClass extends BaseViewClass<ViewProps, Contract.ProductsPanelScopeState> {
  override render({ className }: ViewProps): React.ReactNode {
    const { vsid, scope } = this

    const productCards: ReactNode[] = []
    if (scope.products) {
      for (let i = 0; i < scope.products.length; i++) {
        let product = scope.products[i]
        productCards.push(<ProductCard key={product.id} vsid={vsid} product={product} />)
      }
    }

    return (
      <div className={clsx(Sel.productsPanel, className)}>
        <div className={Sel.productGrid}>{productCards}</div>
      </div>
    )
  }
}
export default BaseViewClass.FC(ProductPanelClass, Contract.ProductsPanelScope.CLASS_ID)

// :: Internal - ProductCard

type ProductCardProps = {
  vsid: string
  product: Contract.ProductInfo
}

class ProductCardClass extends BasePanelClass<ProductCardProps> {
  vsid!: string
  product!: Contract.ProductInfo

  override render({ vsid, product }: ProductCardProps): React.ReactNode {
    this.vsid = vsid
    this.product = product

    return (
      <div className={Sel.productCard} onClick={this.emitOpenProduct}>
        <div className={Sel.productCardImage}>
          <img className={Sel.productCardImg} src={EndpointUtils.productImagePath(product.id)} alt={product.name} />
        </div>
        <div className={Sel.productCardBody}>
          <p className={Sel.productCardName}>{product.name}</p>
          <span className={Sel.productCardPrice}>{NumberUtils.formatCurrency(product.price)}</span>
        </div>
      </div>
    )
  }

  // :: Emissors

  emitOpenProduct = () => {
    const { vsid, product } = this
    Contract.ProductsPanelScope.onOpenProduct(vsid, product.id)
  }
}

const ProductCard = BasePanelClass.FC(ProductCardClass)
