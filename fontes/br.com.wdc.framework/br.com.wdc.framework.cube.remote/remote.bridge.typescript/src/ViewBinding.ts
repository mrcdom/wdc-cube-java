import * as LangUtils from "./utils/LangUtils"
import { NOOP_VOID } from "./constants"

/** The key that marks a scope sent as a patch (docs/bridge-skeleton-protocol.md §11). */
export const PATCH = "~"

/** Holds one view's scope, as the host last published it. */
export class ViewBinding {
  private readonly __svid: string
  private readonly __scope: Record<string, unknown> = {}

  /** Draws the view again; set by the technology that draws it, called when a new scope arrives. */
  forceUpdate = NOOP_VOID

  constructor(svid: string) {
    this.__svid = svid
  }

  getId() {
    return this.__svid
  }

  getScope() {
    return this.__scope
  }

  /**
   * Holds what the user typed in a field of the form, as the scope's value of it (`null` none), and draws the view
   * again: a value the host writes back that differs from what was typed is then a change the view sees.
   */
  setField(name: string, value: unknown) {
    if (value === null || value === undefined) {
      delete this.__scope[name]
    } else {
      this.__scope[name] = value
    }
    this.forceUpdate()
  }

  /**
   * Takes a scope from the host: a whole one replaces what the view had; a patch (`"~": true`) is merged field by
   * field — each field it carries replaces the one before, a `null` removes it, and the fields it does not carry stay.
   */
  setScope(scope: Record<string, unknown>) {
    if (scope[PATCH] === true) {
      for (const [name, value] of Object.entries(scope)) {
        if (name === PATCH) {
          continue
        }
        if (value === null) {
          delete this.__scope[name]
        } else {
          this.__scope[name] = value
        }
      }
    } else if (scope !== this.__scope) {
      // the view's own scope, given back after a change made in place, stays as it is
      LangUtils.deleteProperties(this.__scope)
      Object.assign(this.__scope, scope)
      delete this.__scope[PATCH]
    }
    this.forceUpdate()
  }
}
