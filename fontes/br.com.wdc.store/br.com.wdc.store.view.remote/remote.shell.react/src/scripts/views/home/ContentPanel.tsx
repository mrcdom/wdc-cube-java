import React from "react"
import bridge, { BasePanelClass } from "@root/bridge"

type ContentPanelProps = {
  contentViewId?: string
  productsPanelViewId?: string
}

class ContentPanelClass extends BasePanelClass<ContentPanelProps> {
  override render({ contentViewId, productsPanelViewId }: ContentPanelProps) {
    if (contentViewId) {
      return bridge.createView(contentViewId)
    }

    return <>{bridge.createView(productsPanelViewId)}</>
  }
}

export default BasePanelClass.FC(ContentPanelClass)
