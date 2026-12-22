/** An alert of the browser view: the client turns its `id` and `args` into its text (`-1`: the unexpected error). */
export type BrowserAlert = {
  id: number
  args?: string[]
}

/** The scope of the browser view (instance 0 of `BROWSER_VID`): the root of every screen. */
export type BrowserScope = {
  contentViewId?: string
  submitting?: boolean

  /**
   * The alert on screen, or none. The same alert shown again comes again as the same value: it is drawn whenever the
   * scope that carries it comes.
   */
  alertMessage?: BrowserAlert | null

  /** The client's own: the connection dropped, and this is the attempt to connect again (the host never sends it). */
  error?: {
    delay: number
    cause: unknown
    numAttempt: number
  }
}

/** The form fields queued for the next request, under each view's vsid, plus the request's own fields. */
export type FormMapType = {
  requestId?: number
  event?: string[]
} & Record<string, unknown>

/**
 * A form value that goes out ciphered with the connection key (a password): kept as typed until its request is sent,
 * and ciphered then, with the key of the connection it goes on. Ciphered when typed, a value queued while the
 * connection was down would carry the old connection's key, which the next handshake replaces: unreadable.
 */
export class SecretValue {
  constructor(readonly text: string) {}

  /** Never written as it is: a secret that reaches JSON.stringify without being ciphered is a bug. */
  toJSON(): never {
    throw new Error("A secret form value must be ciphered before it goes out")
  }

  toString() {
    return "SecretValue(***)"
  }
}
