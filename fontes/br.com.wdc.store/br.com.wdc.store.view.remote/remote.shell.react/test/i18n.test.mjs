import { test } from "node:test"

// a fixed zone for the date-time arguments (UTC-3 all year)
process.env.TZ = "America/Sao_Paulo"
import assert from "node:assert/strict"

import {
  addTexts,
  dateText,
  dateTimeText,
  languageOf,
  numberText,
  text,
  translate,
} from "../src/scripts/generated/messages.ts"
import ptBR from "../src/scripts/generated/messages.pt-BR.ts"
import { formatPattern } from "../src/scripts/utils/DatePattern.ts"

// what the shell loads before it draws
addTexts("pt-BR", ptBR)

test("a browser tag maps to the catalog's language", () => {
  assert.equal(languageOf("pt-BR"), "pt-BR")
  assert.equal(languageOf("pt-PT"), "pt-BR")
  assert.equal(languageOf("pt"), "pt-BR")
  assert.equal(languageOf("en-GB"), "en-US")
  assert.equal(languageOf("fr-FR"), "en-US")
  assert.equal(languageOf(undefined), "en-US")
})

test("dates follow the pattern of each language", () => {
  const date = new Date(2026, 10, 5, 14, 7)
  assert.equal(formatPattern(date, text("en-US", "format.date")), "11/05/2026")
  assert.equal(formatPattern(date, text("pt-BR", "format.date")), "05/11/2026")
  assert.equal(formatPattern(date, text("en-US", "format.dateTime")), "11/05/2026 2:07 PM")
  assert.equal(formatPattern(date, text("pt-BR", "format.dateTime")), "05/11/2026 14:07")
  assert.equal(formatPattern(new Date(2026, 0, 1, 0, 30), "h:mm a"), "12:30 AM")
})

test("a wire message with args is translated", () => {
  const message = { key: "error.signin.tooManySeconds", args: { seconds: "30" } }
  assert.match(translate("en-US", message), /30 s/)
  assert.match(translate("pt-BR", message), /30/)
  assert.notEqual(translate("pt-BR", message), translate("en-US", message))
  assert.equal(translate("pt-BR", { key: "error.unexpected" }), text("pt-BR", "error.unexpected"))
  assert.equal(translate("en-US", undefined), "")
})

test("a number argument is grouped with the separators of each language", () => {
  assert.equal(numberText("en-US", "1234567.25"), "1,234,567.25")
  assert.equal(numberText("pt-BR", "1234567.25"), "1.234.567,25")
  assert.equal(numberText("en-US", "-3"), "-3")
  assert.equal(numberText("pt-BR", "999"), "999")
  const message = { key: "error.cart.quantityAboveMaximum", args: { max: "9999" } }
  assert.match(translate("en-US", message), /at most 9,999 of/)
  assert.match(translate("pt-BR", message), /máximo 9\.999 de/)
})

test("date and date-time arguments follow the patterns of each language", () => {
  assert.equal(dateText("en-US", "2026-12-18"), "12/18/2026")
  assert.equal(dateText("pt-BR", "2026-12-18"), "18/12/2026")
  assert.equal(dateTimeText("en-US", "2026-12-18T13:40:00Z"), "12/18/2026 10:40 AM")
  assert.equal(dateTimeText("pt-BR", "2026-12-18T13:40:00Z"), "18/12/2026 10:40")
  assert.equal(dateTimeText("pt-BR", "2026-12-18T23:40:00.5-03:00"), "18/12/2026 23:40")
})

test("a value that does not read as its type shows as it is", () => {
  assert.equal(numberText("en-US", "12a"), "12a")
  assert.equal(numberText("en-US", "1e3"), "1e3")
  assert.equal(dateText("en-US", "2026-02-30"), "2026-02-30")
  assert.equal(dateText("en-US", "18/12/2026"), "18/12/2026")
  assert.equal(dateTimeText("en-US", "2026-12-18 13:40"), "2026-12-18 13:40")
  const message = { key: "error.signin.tooManySeconds", args: { seconds: "soon" } }
  assert.equal(translate("en-US", message), "Too many failed sign-ins. Try again in soon s.")
})

test("a nested message is shown in the same language", () => {
  const nested = { key: "error.signin.tooManySeconds", args: { seconds: "1500" } }
  const message = { key: "error.unexpectedWithCause", args: { cause: nested } }
  assert.equal(
    translate("en-US", message),
    "An unexpected error occurred: Too many failed sign-ins. Try again in 1,500 s.",
  )
  assert.equal(
    translate("pt-BR", message),
    "Ocorreu um erro inesperado: Muitas tentativas de entrada sem sucesso. Tente de novo em 1.500 s.",
  )
  assert.equal(translate("en-US", { key: "error.accessDenied", args: { reason: null } }), "Access denied: ")
})
