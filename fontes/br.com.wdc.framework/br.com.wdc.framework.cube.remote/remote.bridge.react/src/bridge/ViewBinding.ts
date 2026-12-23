import * as LangUtils from "../utils/LangUtils"
import { NOOP_VOID } from "./constants"

/** The key that marks a scope sent as a patch (docs/bridge-skeleton-protocol.md §11). */
export const PATCH = "~"

export class ViewBinding {
  private readonly __svid: string
  private readonly __values: Record<string, unknown> = {}

  forceUpdate = NOOP_VOID

  constructor(svid: string) {
    this.__svid = svid
  }

  getId() {
    return this.__svid
  }

  getValues() {
    return this.__values
  }

  /** The whole scope, as the host sent it: replaces what the view had. */
  setValues(values: Record<string, unknown>) {
    LangUtils.deleteProperties(this.__values)
    Object.assign(this.__values, values)
    delete this.__values[PATCH]
    this.forceUpdate()
  }

  /**
   * A patch of the scope (`"~": true`): each field it carries replaces the one before, a `null` removes it, and the
   * fields it does not carry stay.
   */
  patchValues(values: Record<string, unknown>) {
    for (const [name, value] of Object.entries(values)) {
      if (name === PATCH) {
        continue
      }
      if (value === null) {
        delete this.__values[name]
      } else {
        this.__values[name] = value
      }
    }
    this.forceUpdate()
  }
}
