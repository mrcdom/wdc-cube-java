/** What the bridge keeps in each entry it makes: the addresses of the entries before it, the first to the last. */
type EntryState = { trail?: string[] }

/** How many addresses before it an entry keeps: a replace goes back over no more entries than these. */
const TRAIL_LIMIT = 32

/**
 * While a step back the bridge took is on its way (its `popstate` has not come yet), the address the entry it lands on
 * gets once it comes: the one the step was for, or the newest the host gave meanwhile. `null` when no step is on its
 * way.
 */
let steppingBackTo: string | null = null

function trailOf(state: unknown): string[] {
  const trail = (state as EntryState | null)?.trail
  return Array.isArray(trail) ? trail : []
}

/** The place an address names: its text before the `?`, without the `#`. */
function placeOf(hash: string): string {
  const end = hash.indexOf("?")
  return (end < 0 ? hash : hash.substring(0, end)).replace(/^#/, "")
}

/**
 * Shows `uri` as the page's address. The page's first one and the answer to a Back or Forward take the place of the
 * browser's entry (`replace`): the first would otherwise leave behind the address the page was opened at, which Back
 * would revisit, and the answer to a Back is the entry the browser is at. Any other address is a new entry, which
 * keeps the addresses of the entries before it; the address the page is at already, none.
 *
 * An address that replaces as the application asked (`asked`: the places whose entries go too, `uriReplaceUnder`,
 * none for the current entry alone) takes the place of the current entry and of the entries just before it under
 * those places: it lands on the earliest of them, or goes back to the entry before them when it is that address, so
 * Back from there does not come to the entries left. The `popstate` of that Back tells the host nothing: the page is at
 * its address already, or {@link landed} writes the address in the entry it came to. While that step is on its way,
 * the newest address waits for it, and takes the place of the entry it lands on: the page does not write in the entry
 * it is leaving, and a second replace goes no further back than the first. Whether the address changed: while the step
 * is on its way, whether it differs from the one the entry it lands on gets.
 */
export function showAddress(uri: string, replace: boolean, asked: ReadonlySet<string> | null): boolean {
  const hash = `#${uri}`
  if (steppingBackTo !== null) {
    const changed = steppingBackTo !== hash
    steppingBackTo = hash
    return changed
  }
  if (globalThis.location.hash === hash) {
    return false
  }
  const state = globalThis.history.state as EntryState | null
  if (replace && asked !== null) {
    const trail = trailOf(state)
    let under = 0
    while (under < trail.length && asked.has(placeOf(trail[trail.length - 1 - under]))) {
      under++
    }
    if (trail[trail.length - 1 - under] === hash) {
      steppingBackTo = hash
      globalThis.history.go(-(under + 1))
    } else if (under > 0) {
      steppingBackTo = hash
      globalThis.history.go(-under)
    } else {
      globalThis.history.replaceState(state, "", hash)
    }
  } else if (replace) {
    globalThis.history.replaceState(state, "", hash)
  } else {
    const next: EntryState = { trail: [...trailOf(state), globalThis.location.hash].slice(-TRAIL_LIMIT) }
    globalThis.history.pushState(next, "", hash)
  }
  return true
}

/**
 * Whether this `popstate` is the end of a step back {@link showAddress} took over several entries: the address it was
 * for takes the place of the entry the browser came to, and the host, which published it, is told nothing.
 */
export function landed(): boolean {
  const landing = steppingBackTo
  if (landing === null) {
    return false
  }
  steppingBackTo = null
  if (globalThis.location.hash !== landing) {
    globalThis.history.replaceState(globalThis.history.state, "", landing)
  }
  return true
}

/** Forgets a step back still on its way: the page starts again. */
export function resetHistory() {
  steppingBackTo = null
}
