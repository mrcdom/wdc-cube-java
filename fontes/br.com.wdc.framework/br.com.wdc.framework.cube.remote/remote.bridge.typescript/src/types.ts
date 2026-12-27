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

  /**
   * The client's own: the connection dropped, and this is the attempt to connect again (the host never sends it). Data
   * only, like the rest of a scope: the socket's event stays out.
   */
  error?: {
    delay: number
    numAttempt: number
  }
}

/** The form fields queued for the next request, under each view's vsid, plus the request's own fields. */
export type FormMapType = {
  requestId?: number
  event?: string[]
} & Record<string, unknown>
