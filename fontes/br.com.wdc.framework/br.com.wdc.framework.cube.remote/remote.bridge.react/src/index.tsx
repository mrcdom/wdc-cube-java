// Public entry of wdc-cube-remote-bridge-react: the React side of wdc-cube-remote-bridge.
export { default } from "./Bridge"
export type { IViewFactory, ViewComponent, ViewProps } from "./ReactViews"
export { BaseViewClass, BasePanelClass } from "./ViewClasses"

// What a React shell needs from the protocol's client, so that it imports a single package
export {
  BROWSER_VID,
  BROWSER_VSID,
  CLIENT_ALERT_ID,
  ON_ALERT_OK,
  OUTDATED_MESSAGE,
  ViewBinding,
} from "wdc-cube-remote-bridge"
export type { BridgeOptions, BrowserAlert, BrowserScope } from "wdc-cube-remote-bridge"
