// Public entry of wdc-cube-java-remote-bridge-react: the React side of wdc-cube-java-remote-bridge.
export { default, BrowserEmitter } from "./Bridge"
export type { IViewFactory, ViewProps } from "./ReactViews"
export { BaseViewClass, BasePanelClass } from "./ViewClasses"

// What a React shell needs from the protocol's client, so that it imports a single package
export {
  BROWSER_VID,
  BROWSER_VSID,
  CLIENT_ALERT_ID,
  ON_ALERT_OK,
  OUTDATED_MESSAGE,
  ViewBinding,
} from "wdc-cube-java-remote-bridge"
export type { BridgeOptions, BrowserAlert, BrowserScope, EmitterClass, StateOf } from "wdc-cube-java-remote-bridge"
