import { test, expect } from "@playwright/test"

// The API's interactive documentation through nginx: the sign-in bar gets an access token, shows it to copy, and
// Swagger UI's calls carry it; signing out takes it back.

// The live answer of an operation: its status, and its body
const status = (op) => op.locator(".live-responses-table tbody .response-col_status").first()
const answer = (op) => op.locator(".live-responses-table tbody .microlight").first()

test("OpenAPI: signs in, shows the token, and a protected call carries it", async ({ page }) => {
  await page.goto("/openapi/")
  await expect(page.getByRole("heading", { name: /WDC Store API/ })).toBeVisible()

  // Signed out, a protected call is refused
  const session = page.locator("#operations-session-SessionQuery")
  await session.locator(".opblock-summary-control").click()
  const tryItOut = session.getByRole("button", { name: "Try it out" })
  if (await tryItOut.isVisible()) await tryItOut.click()
  await session.getByRole("button", { name: "Execute" }).click()
  await expect(status(session)).toHaveText("401")

  await page.locator("#inp-user").fill("jdoe")
  await page.locator("#inp-pass").fill("jdoe")
  await page.locator("#btn-login").click()
  await expect(page.locator("#auth-status")).toHaveText("Signed in as jdoe")

  // The token the bar shows is the one the server accepts
  const token = await page.locator("#inp-token").inputValue()
  expect(token.split(".")).toHaveLength(3)
  const direct = await page.request.get("/api/session", { headers: { Authorization: `Bearer ${token}` } })
  expect(direct.status()).toBe(200)
  await expect(page.locator("#token-expiry")).toContainText("expires at")

  // Swagger UI's call carries it
  await session.getByRole("button", { name: "Execute" }).click()
  await expect(status(session)).toHaveText("200")
  await expect(answer(session)).toContainText("John Doe")
  await expect(session.locator(".curl").first()).toContainText(`Authorization: Bearer ${token}`)

  // A renewal's token is the one the bar shows, and the calls carry from then on (within the same second as the
  // sign-in it may be the same token: its times are in seconds)
  const [refresh] = await Promise.all([
    page.waitForResponse((r) => r.url().endsWith("/api/auth/refresh")),
    page.locator("#btn-renew").click(),
  ])
  expect(refresh.status()).toBe(200)
  const renewed = (await refresh.json()).accessToken
  await expect(page.locator("#inp-token")).toHaveValue(renewed)
  await session.getByRole("button", { name: "Execute" }).click()
  await expect(session.locator(".curl").first()).toContainText(`Authorization: Bearer ${renewed}`)

  // Signing out ends the session: its token is refused, and the calls carry none
  await page.locator("#btn-logout").click()
  await expect(page.locator("#auth-status")).toHaveText("Not signed in")
  await expect(page.locator("#token-bar")).toBeHidden()
  const after = await page.request.get("/api/session", { headers: { Authorization: `Bearer ${renewed}` } })
  expect(after.status()).toBe(401)
  await session.getByRole("button", { name: "Execute" }).click()
  await expect(status(session)).toHaveText("401")
  await expect(session.locator(".curl").first()).not.toContainText("Authorization")
})
