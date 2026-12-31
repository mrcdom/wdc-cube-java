import { t, LANGUAGE } from "@root/utils/I18n"
import { dateText } from "@root/generated/messages"
import type { IsoDate } from "@root/generated/contract/iso"

/** A day (ISO, as the presentation made it in the client's time zone) with the catalog's `format.date`. */
export function formatDate(day: IsoDate | null | undefined) {
  if (day === undefined || day == null) {
    return t("format.dateUnavailable")
  }
  return dateText(LANGUAGE, day)
}
