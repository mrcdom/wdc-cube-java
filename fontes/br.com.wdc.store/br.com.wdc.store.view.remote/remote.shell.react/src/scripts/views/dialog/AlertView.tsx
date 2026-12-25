import React from "react"
import { BaseViewClass } from "@root/bridge"
import { Button } from "@root/swc"
import Sel from "./dialog-sel"
import DialogFrame from "./DialogFrame"
import { t, tm } from "@root/utils/I18n"
import type { MessageKey } from "@root/generated/messages"
import { AlertEmitter } from "@root/generated/contract/br/com/wdc/framework/cube/AlertScope"

/** How each severity reads: its accent, its icon and its own title. */
const SEVERITIES: Record<string, { accent: string; icon: string; title: MessageKey }> = {
  INFO: { accent: Sel.info, icon: "bi-info-circle", title: "dialog.alertTitleInfo" },
  SUCCESS: { accent: Sel.success, icon: "bi-check-circle", title: "dialog.alertTitleSuccess" },
  WARNING: { accent: Sel.warning, icon: "bi-exclamation-triangle", title: "dialog.alertTitleWarning" },
  ERROR: { accent: Sel.error, icon: "bi-exclamation-circle", title: "dialog.alertTitleError" },
}

/** A notice the user closes, by its button or any other way. */
export default class AlertView extends BaseViewClass<AlertEmitter> {
  // :: Renderes

  override render() {
    const { scope } = this
    const severity = SEVERITIES[scope.severity ?? "INFO"] ?? SEVERITIES.INFO
    return (
      <DialogFrame
        accent={severity.accent}
        icon={severity.icon}
        title={scope.title ? tm(scope.title) : t(severity.title)}
        message={tm(scope.message)}
        onDismiss={this.emitClose}
      >
        <Button id="dialog-close" variant="accent" onClick={this.emitClose}>
          {t("dialog.close")}
        </Button>
      </DialogFrame>
    )
  }

  // :: Emissors

  readonly emitClose = () => {
    this.send.onClose()
  }
}
