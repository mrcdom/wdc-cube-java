// Public entry of wdc-cube-java-remote-bridge-solid: the Solid side of wdc-cube-java-remote-bridge.
export { default } from "./Bridge"
export type { IViewFactory, ViewComponent, ViewProps } from "./SolidViews"

// What a Solid shell needs from the protocol's client, so that it imports a single package
export {
  BROWSER_VID,
  BROWSER_VSID,
  CLIENT_ALERT_ID,
  ON_ALERT_OK,
  OUTDATED_MESSAGE,
  ViewBinding,
} from "wdc-cube-java-remote-bridge"
export type { BridgeOptions, BrowserAlert, BrowserScope } from "wdc-cube-java-remote-bridge"
