import React from "react"
import { BaseViewClass } from "@root/bridge"
import { Button } from "@root/swc"
import Sel from "./dialog-sel"
import DialogFrame from "./DialogFrame"
import { t, tm } from "@root/utils/I18n"
import { ConfirmEmitter } from "@root/generated/contract/br/com/wdc/framework/cube/ConfirmScope"

/** A question answered yes or no; closed any other way, the answer is no. */
export default class ConfirmView extends BaseViewClass<ConfirmEmitter> {
  // :: Renderes

  override render() {
    const { scope } = this
    return (
      <DialogFrame
        accent={Sel.question}
        icon="bi-question-circle"
        title={scope.title ? tm(scope.title) : t("dialog.confirmTitle")}
        message={tm(scope.message)}
        onDismiss={this.emitNo}
      >
        <Button id="dialog-no" variant="secondary" onClick={this.emitNo}>
          {t("dialog.no")}
        </Button>
        <Button id="dialog-yes" variant="accent" onClick={this.emitYes}>
          {t("dialog.yes")}
        </Button>
      </DialogFrame>
    )
  }

  // :: Emissors

  readonly emitYes = () => {
    this.send.onYes()
  }

  readonly emitNo = () => {
    this.send.onNo()
  }
}
