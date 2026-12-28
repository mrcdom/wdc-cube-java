import {
  type Language,
  type Message,
  type MessageArg,
  type MessageKey,
  languageOf,
  loadLanguage,
  text,
  translate,
} from "@root/generated/messages"
import type { Message as WireMessage } from "@root/generated/contract/br/com/wdc/store/i18n/Message"

/** The language of the shell, taken once from the browser at startup. */
export const LANGUAGE: Language = languageOf(typeof navigator !== "undefined" ? navigator.language : undefined)

/** Settles once the texts of the shell's language are here: the shell draws after it. */
export const LANGUAGE_LOADED: Promise<void> = loadLanguage(LANGUAGE)

/** The text of a catalog key in the shell's language, each placeholder replaced by its argument, formatted by its type. */
export function t(key: MessageKey, args?: Record<string, MessageArg>): string {
  return text(LANGUAGE, key, args)
}

/** The text of a message from the presentation (`{key, args}` on the wire) in the shell's language. */
export function tm(message: Message | WireMessage | null | undefined): string {
  return translate(LANGUAGE, message as Message | null | undefined)
}

export type { Message, MessageArg }
