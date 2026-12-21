/**
 * CSS selectors of the dialog module (confirmations and alerts).
 * Imported by the dialog views — do not reference dialog.scss directly from the views.
 */
import GlobalSel from "@root/global-sel"

import "./dialog.scss"

const DialogSel = {
  ...GlobalSel,

  // :: Frame

  backdrop: "wdc-dialog__backdrop",
  card: "wdc-dialog",
  header: "wdc-dialog__header",
  iconBox: "wdc-dialog__icon-box",
  icon: "wdc-dialog__icon",
  title: "wdc-dialog__title",
  message: "wdc-dialog__message",
  actions: "wdc-dialog__actions",

  // :: Accent, by what the dialog says

  question: "wdc-dialog--question",
  info: "wdc-dialog--info",
  success: "wdc-dialog--success",
  warning: "wdc-dialog--warning",
  error: "wdc-dialog--error",
} as const

export default DialogSel
