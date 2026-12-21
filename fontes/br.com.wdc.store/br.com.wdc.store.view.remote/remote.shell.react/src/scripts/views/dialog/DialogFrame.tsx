import React from "react"
import clsx from "clsx"
import Sel from "./dialog-sel"

export type DialogFrameProps = {
  /** The accent's class (`Sel.question`, `Sel.success`...). */
  accent: string
  /** The Bootstrap icon's class. */
  icon: string
  title: string
  message: string
  /** The buttons, in their order. */
  children: React.ReactNode
  /** Closing it any other way than a button: Escape or a click on the backdrop. */
  onDismiss: () => void
}

/** A dialog over the content: the backdrop, the centered card with its title, message and buttons. */
export default function DialogFrame({ accent, icon, title, message, children, onDismiss }: DialogFrameProps) {
  const titleId = React.useId()

  // Escape closes it, wherever the focus is; the listener leaves with the dialog
  const dismissRef = React.useRef(onDismiss)
  dismissRef.current = onDismiss
  React.useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault()
        dismissRef.current()
      }
    }
    document.addEventListener("keydown", onKeyDown)
    return () => document.removeEventListener("keydown", onKeyDown)
  }, [])

  const onBackdropClick = (e: React.MouseEvent) => {
    if (e.target === e.currentTarget) {
      onDismiss()
    }
  }

  return (
    <div className={Sel.backdrop} onClick={onBackdropClick}>
      <div className={clsx(Sel.card, accent)} role="dialog" aria-modal="true" aria-labelledby={titleId}>
        <div className={Sel.header}>
          <div className={Sel.iconBox}>
            <i className={clsx("bi", icon, Sel.icon)}></i>
          </div>
          <h5 id={titleId} className={Sel.title}>
            {title}
          </h5>
        </div>
        <p className={Sel.message}>{message}</p>
        <div className={Sel.actions}>{children}</div>
      </div>
    </div>
  )
}
