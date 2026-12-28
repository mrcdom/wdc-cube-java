/**
 * CSS selectors of the browser module (root shell).
 * Imported by BrowserView.tsx — do not reference browser.scss directly from the views.
 */
import { moduleSel } from "@root/global-sel"

import "./browser.scss"

const BrowserSel = moduleSel({
  // :: Browser

  host: "wdc-browser",
  container: "wdc-browser__container",
  loadingBar: "wdc-browser__loading-bar",
  content: "wdc-browser__content",
})

export default BrowserSel
