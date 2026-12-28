import React from "react"
import * as ReactDOM from "react-dom/client"
import clsx from "clsx"

import bridge, { BrowserEmitter } from "./bridge"
import { Theme } from "./swc"
import GlobalSel from "./global-sel"
import { LANGUAGE, LANGUAGE_LOADED, t } from "./utils/I18n"

import BrowserView from "./views/browser/BrowserView"
import SlotView, { SLOT_VIEW_ID } from "./views/SlotView"
import RootView from "./views/RootView"
import LoginView from "./views/login/LoginView"
import RestrictedView from "./views/home/HomeView"
import CartView from "./views/cart/CartView"
import CartItemView from "./views/cart/CartItemView"
import ReceiptView from "./views/receipt/ReceiptView"
import ProductView from "./views/product/ProductView"
import ProductsPanel from "./views/home/ProductsPanel"
import PurchasesPanel from "./views/home/PurchasesPanel"
import ConfirmView from "./views/dialog/ConfirmView"
import AlertView from "./views/dialog/AlertView"
import { RootEmitter } from "./generated/contract/presenter/RootScope"
import { LoginEmitter } from "./generated/contract/presenter/open/login/LoginScope"
import {
  HomeEmitter,
  ProductsPanelEmitter,
  PurchasesPanelEmitter,
} from "./generated/contract/presenter/restricted/home/HomeScope"
import { CartEmitter, CartItemEmitter } from "./generated/contract/presenter/restricted/cart/CartScope"
import { ReceiptEmitter } from "./generated/contract/presenter/restricted/receipt/ReceiptScope"
import { ProductEmitter } from "./generated/contract/presenter/restricted/products/ProductScope"
import { ConfirmEmitter } from "./generated/contract/br/com/wdc/framework/cube/ConfirmScope"
import { AlertEmitter } from "./generated/contract/br/com/wdc/framework/cube/AlertScope"

document.documentElement.lang = LANGUAGE

// the shell's language first: its texts are in a file of their own
LANGUAGE_LOADED.then(start)

function start() {
  // the bridge is configured before anything uses it: registering a view makes it
  bridge.configure("~rr:", {
    outdatedMessage: t("connection.outdatedPage"),
    takenOverMessage: t("connection.replacedPage"),
    insecureMessage: t("connection.insecurePage"),
  })
  bridge.register(BrowserEmitter, BrowserView)
  bridge.register(SLOT_VIEW_ID, SlotView)
  bridge.register(RootEmitter, RootView)
  bridge.register(LoginEmitter, LoginView)
  bridge.register(HomeEmitter, RestrictedView)
  bridge.register(CartEmitter, CartView)
  bridge.register(CartItemEmitter, CartItemView)
  bridge.register(ReceiptEmitter, ReceiptView)
  bridge.register(ProductEmitter, ProductView)
  bridge.register(ProductsPanelEmitter, ProductsPanel)
  bridge.register(PurchasesPanelEmitter, PurchasesPanel)
  bridge.register(ConfirmEmitter, ConfirmView)
  bridge.register(AlertEmitter, AlertView)

  const domContainer = document.querySelector("#root") as HTMLElement | null
  if (!domContainer) return
  domContainer.style.height = "100%"
  const root = ReactDOM.createRoot(domContainer)
  root.render(
    <Theme color="light" scale="medium" className={clsx(GlobalSel.flexCol, GlobalSel.hFull, GlobalSel.overflowHidden)}>
      {bridge.createBrowserView()}
    </Theme>,
  )
}
