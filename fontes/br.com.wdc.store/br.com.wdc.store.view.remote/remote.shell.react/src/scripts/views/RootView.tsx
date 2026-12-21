import React from "react"
import bridge, { type ViewProps } from "@root/bridge"
import { BaseViewClass } from "@root/utils/ViewUtils"
import GlobalSel from "@root/global-sel"
import { t, tm } from "@root/utils/I18n"
import { showErrorToast } from "@root/utils/Toast"
import { RootEmitter, type RootState } from "@root/generated/contract/presenter/RootScope"

class RootViewClass extends BaseViewClass<ViewProps, RootState> {
  /** The count of the last unexpected error shown. */
  private shownErrorSeq = 0

  // :: Renderes

  override render({ className }: ViewProps) {
    const { scope } = this

    // An unexpected error: a toast over the content, once per error. The action that failed changed nothing, so the
    // content stays on the screen
    const errorSeq = scope.errorSeq ?? 0
    if (errorSeq !== this.shownErrorSeq) {
      this.shownErrorSeq = errorSeq
      if (scope.errorMessage) {
        showErrorToast(tm(scope.errorMessage))
      }
    }

    const content = scope.contentViewId ? (
      bridge.createView(scope.contentViewId)
    ) : (
      <div className={GlobalSel.alertError} style={{ margin: "16px" }}>
        <span className={GlobalSel.alertErrorIcon}>
          <i className="bi bi-exclamation-circle"></i>
        </span>
        <span className={GlobalSel.alertErrorText}>{t("home.missingContent")}</span>
      </div>
    )

    // The confirmation or alert on screen, a modal over the content
    return (
      <>
        {content}
        {scope.dialogViewId && bridge.createView(scope.dialogViewId)}
      </>
    )
  }
}

export default BaseViewClass.FC(RootViewClass, RootEmitter.CLASS_ID)
