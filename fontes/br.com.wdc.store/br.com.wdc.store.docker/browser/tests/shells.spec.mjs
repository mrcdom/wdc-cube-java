import { test, expect } from "@playwright/test"

// Each web frontend through nginx: sign in, and where the screen allows it, buy a product and see the receipt; on React,
// a change of price offered to the administrator only; on every one, the dialogs that ask before signing out and
// before removing a cart item.
// The remote shells' socket is routed by its session id; teavm.web's REST calls by their session's Authorization header.

const RECEIPT = "Purchase completed successfully!"

// The trace does not keep the socket's frames, where a remote shell's answers are: each test records them, with the
// page's console, and a failed one attaches them (and prints the last ones to the log).
let wire = []

test.beforeEach(async ({ page }) => {
  wire = []
  const at = () => new Date().toISOString().slice(11, 23)
  page.on("console", (m) => wire.push(`${at()} console.${m.type()} ${m.text()}`))
  page.on("websocket", (ws) => {
    wire.push(`${at()} open ${ws.url()}`)
    ws.on("framesent", (f) => wire.push(`${at()} >> ${String(f.payload).slice(0, 2000)}`))
    ws.on("framereceived", (f) => wire.push(`${at()} << ${String(f.payload).slice(0, 2000)}`))
    ws.on("close", () => wire.push(`${at()} closed`))
  })
})

test.afterEach(async ({}, testInfo) => {
  if (testInfo.status !== testInfo.expectedStatus) {
    await testInfo.attach("socket-and-console.txt", { body: wire.join("\n"), contentType: "text/plain" })
    console.log(wire.slice(-30).join("\n"))
  }
})

test("React: signs in, buys a product and sees the receipt", async ({ page }) => {
  await page.goto("/remote.shell.react/")
  await page.getByRole("textbox", { name: "Username" }).fill("jdoe")
  await page.getByRole("textbox", { name: "Password" }).fill("jdoe")
  await page.getByRole("button", { name: "Sign in" }).click()
  await expect(page.getByText("John Doe")).toBeVisible()

  await page.getByText("Wilson Ball").first().click()
  await page.getByText("Add to Cart").click()
  await page.getByText("Checkout").click()
  await expect(page.getByText(RECEIPT)).toBeVisible()
})

// A price only a role that may change it is offered, and the server checks it again (a customer's attempt over REST is
// refused with 403 in check.py). The test puts the price back, so the other tests see the seeded one.
async function signInReact(page, user) {
  await page.goto("/remote.shell.react/")
  await page.getByRole("textbox", { name: "Username" }).fill(user)
  await page.getByRole("textbox", { name: "Password" }).fill(user)
  await page.getByRole("button", { name: "Sign in" }).click()
}

// The change is asked first ("Change the price of ... from ... to ...?"), and once made an alert says so: the test
// answers yes and closes the alert, and the dialog leaves the screen each time.
async function changePriceReact(page, price) {
  await page.locator("#product-new-price input").fill(price)
  await page.locator("#product-change-price").click()

  const dialog = page.getByRole("dialog")
  await expect(dialog).toContainText("Change the price of Wilson Ball")
  await expect(dialog).toContainText(`$${price}`)
  await dialog.locator("#dialog-yes").click()

  await expect(dialog).toContainText(`The price of Wilson Ball is now $${price}.`)
  await dialog.locator("#dialog-close").click()
  await expect(dialog).toHaveCount(0)
}

test("React: an administrator is offered a change of price and makes it", async ({ page }) => {
  await signInReact(page, "admin")
  await page.getByText("Wilson Ball").first().click()
  await changePriceReact(page, "12.34")
  await expect(page.getByText("$12.34")).toBeVisible()
  await changePriceReact(page, "45.30")
  await expect(page.getByText("$45.30")).toBeVisible()
})

test("React: a customer is not offered a change of price", async ({ page }) => {
  await signInReact(page, "jdoe")
  await expect(page.getByText("John Doe")).toBeVisible()
  await page.getByText("Wilson Ball").first().click()
  await expect(page.getByText("Add to Cart")).toBeVisible()
  await expect(page.locator("#product-change-price")).toHaveCount(0)
})

// The Spectrum Web Components of the TeaVM frontends take their values and clicks from their own elements: the
// test sets them there, as a user's typing and clicking end up doing.
async function signInSwc(page, user) {
  await page.waitForFunction(() => document.querySelectorAll("sp-textfield").length >= 2)
  await page.evaluate((user) => {
    const set = (field, value) => {
      field.value = value
      field.dispatchEvent(new Event("input", { bubbles: true, composed: true }))
      field.dispatchEvent(new Event("change", { bubbles: true, composed: true }))
    }
    const [name, password] = document.querySelectorAll("sp-textfield")
    set(name, user)
    set(password, user)
    ;[...document.querySelectorAll("sp-button")].find((b) => b.textContent.trim() === "Sign in").click()
  }, user)
}

async function clickSwcButton(page, label) {
  await page.waitForFunction(
    (label) => [...document.querySelectorAll("sp-button")].some((b) => b.textContent.trim().startsWith(label)),
    label,
  )
  await page.evaluate(
    (label) => [...document.querySelectorAll("sp-button")].find((b) => b.textContent.trim().startsWith(label)).click(),
    label,
  )
}

test("TeaVM remote shell: signs in and sees Home", async ({ page }) => {
  await page.goto("/remote.shell.teavm/")
  await signInSwc(page, "admin")
  await expect(page.getByText("John Smith")).toBeVisible()
  await expect(page.getByText("Wilson Ball").first()).toBeVisible()
})

test("teavm.web: signs in, buys a product and sees the receipt", async ({ page }) => {
  await page.goto("/teavm.web/")
  await signInSwc(page, "jroe")
  await expect(page.getByText("Jane Roe")).toBeVisible()
  // the products panel loads after the header: wait for the product before clicking it
  await expect(page.locator("p", { hasText: /^\s*2GB Flash Drive\s*$/ }).first()).toBeVisible()

  await page.evaluate(() => {
    const name = [...document.querySelectorAll("p")].find((p) => p.textContent.trim() === "2GB Flash Drive")
    name.parentElement.parentElement.click()
  })
  await clickSwcButton(page, "Add to Cart")
  await clickSwcButton(page, "Checkout")
  await expect(page.getByText(RECEIPT)).toBeVisible()
})

// :: The application's dialogs: signing out and removing a cart item ask first, a "No" changes nothing and a "Yes"
// goes on. Each test signs in itself; a cart is its session's, and signing out empties it. The cart's last item
// removed, the cart leaves for Home, its count back to 0.

const SIGN_OUT_QUESTION = "Sign out? Your cart will be emptied."
const EMPTY_CART = { name: /Cart\s*0$/ }

test("React: signing out asks first, and No keeps Home", async ({ page }) => {
  await signInReact(page, "jdoe")
  await expect(page.getByText("John Doe")).toBeVisible()

  await page.locator(".bi-box-arrow-left").click()
  const dialog = page.getByRole("dialog")
  await expect(dialog).toContainText(SIGN_OUT_QUESTION)
  await dialog.locator("#dialog-no").click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByText("John Doe")).toBeVisible()
  await expect(page.getByText("Wilson Ball").first()).toBeVisible()
})

test("React: signing out asks first, and Yes returns to the sign-in", async ({ page }) => {
  await signInReact(page, "jdoe")
  await expect(page.getByText("John Doe")).toBeVisible()

  await page.locator(".bi-box-arrow-left").click()
  const dialog = page.getByRole("dialog")
  await expect(dialog).toContainText(SIGN_OUT_QUESTION)
  await dialog.locator("#dialog-yes").click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible()
  await expect(page.getByText("John Doe")).toHaveCount(0)
})

test("React: removing a cart item asks first; No keeps it, Yes removes it", async ({ page }) => {
  await signInReact(page, "jdoe")
  await page.getByText("Wilson Ball").first().click()
  await page.getByText("Add to Cart").click()
  await expect(page.getByText("Checkout")).toBeVisible()

  const dialog = page.getByRole("dialog")
  await page.locator(".bi-x-lg").click()
  await expect(dialog).toContainText("Remove Wilson Ball from the cart?")
  await dialog.locator("#dialog-no").click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByText("Wilson Ball")).toBeVisible()

  await page.locator(".bi-x-lg").click()
  await expect(dialog).toContainText("Remove Wilson Ball from the cart?")
  await dialog.locator("#dialog-yes").click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByRole("button", EMPTY_CART)).toBeVisible()
  await expect(page.getByText("Checkout")).toHaveCount(0)
})

// The TeaVM frontends draw the same dialog (a card with role "dialog" over a backdrop, its buttons Spectrum's): the
// test clicks the icon's button and the dialog's buttons on their own elements.
async function clickSwcIcon(page, icon) {
  await page.waitForFunction((icon) => document.querySelector(`.${icon}`) != null, icon)
  await page.evaluate((icon) => document.querySelector(`.${icon}`).closest("sp-action-button").click(), icon)
}

async function answerSwcDialog(page, label) {
  const dialog = page.getByRole("dialog")
  await expect(dialog.locator("sp-button", { hasText: label })).toBeVisible()
  await dialog.evaluate(
    (card, label) => [...card.querySelectorAll("sp-button")].find((b) => b.textContent.trim() === label).click(),
    label,
  )
  await expect(dialog).toHaveCount(0)
}

async function openSwcProduct(page, name) {
  await expect(page.locator("p", { hasText: new RegExp(`^\\s*${name}\\s*$`) }).first()).toBeVisible()
  await page.evaluate((name) => {
    const p = [...document.querySelectorAll("p")].find((p) => p.textContent.trim() === name)
    p.parentElement.parentElement.click()
  }, name)
}

async function expectSwcSignIn(page) {
  await page.waitForFunction(
    () =>
      document.querySelectorAll("sp-textfield").length >= 2 &&
      [...document.querySelectorAll("sp-button")].some((b) => b.textContent.trim() === "Sign in"),
  )
}

for (const [shell, path] of [
  ["TeaVM remote shell", "/remote.shell.teavm/"],
  ["teavm.web", "/teavm.web/"],
]) {
  test(`${shell}: signing out asks first, and No keeps Home`, async ({ page }) => {
    await page.goto(path)
    await signInSwc(page, "jroe")
    await expect(page.getByText("Jane Roe")).toBeVisible()

    await clickSwcIcon(page, "bi-box-arrow-left")
    await expect(page.getByRole("dialog")).toContainText(SIGN_OUT_QUESTION)
    await answerSwcDialog(page, "No")
    await expect(page.getByText("Jane Roe")).toBeVisible()
    await expect(page.locator("p", { hasText: /^\s*2GB Flash Drive\s*$/ }).first()).toBeVisible()
  })

  test(`${shell}: signing out asks first, and Yes returns to the sign-in`, async ({ page }) => {
    await page.goto(path)
    await signInSwc(page, "jroe")
    await expect(page.getByText("Jane Roe")).toBeVisible()

    await clickSwcIcon(page, "bi-box-arrow-left")
    await expect(page.getByRole("dialog")).toContainText(SIGN_OUT_QUESTION)
    await answerSwcDialog(page, "Yes")
    await expectSwcSignIn(page)
    await expect(page.getByText("Jane Roe")).toHaveCount(0)
  })

  test(`${shell}: removing a cart item asks first; No keeps it, Yes removes it`, async ({ page }) => {
    await page.goto(path)
    await signInSwc(page, "jroe")
    await expect(page.getByText("Jane Roe")).toBeVisible()
    await openSwcProduct(page, "2GB Flash Drive")
    await clickSwcButton(page, "Add to Cart")
    await expect(page.locator(".cart-item-name", { hasText: "2GB Flash Drive" })).toBeVisible()

    await clickSwcIcon(page, "bi-x-lg")
    await expect(page.getByRole("dialog")).toContainText("Remove 2GB Flash Drive from the cart?")
    await answerSwcDialog(page, "No")
    await expect(page.locator(".cart-item-name", { hasText: "2GB Flash Drive" })).toBeVisible()

    await clickSwcIcon(page, "bi-x-lg")
    await expect(page.getByRole("dialog")).toContainText("Remove 2GB Flash Drive from the cart?")
    await answerSwcDialog(page, "Yes")
    await expect(page.getByRole("button", EMPTY_CART)).toBeVisible()
    await expect(page.locator(".cart-item-name")).toHaveCount(0)
  })
}

// Flutter web draws on a canvas: the test turns its semantics tree on (the "Enable accessibility" placeholder) and
// reaches the screen through it. A text field takes the keys only once it has the focus, and its first key can still
// be lost: the test types again until the field holds the text.
async function signInFlutter(page, user) {
  await page.goto("/remote.shell.flutter/")
  await page.locator("flt-semantics-placeholder").waitFor({ state: "attached" })
  await page.evaluate(() => document.querySelector("flt-semantics-placeholder").click())
  const type = async (name, text) => {
    const field = page.getByRole("textbox", { name })
    await expect(async () => {
      const box = await field.boundingBox()
      await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2)
      await expect(field).toBeFocused({ timeout: 1_000 })
      await page.keyboard.press("ControlOrMeta+a")
      await page.keyboard.press("Backspace")
      await page.keyboard.type(text, { delay: 50 })
      await expect(field).toHaveValue(text, { timeout: 1_000 })
    }).toPass({ timeout: 20_000 })
  }
  await type("Enter your username", user)
  await type("Enter your password", user)
  await page.getByRole("button", { name: "Sign in" }).click()
}

// The header's first button is the sign-out (an icon, with no label of its own); the dialog is a region named by its
// title.
async function signOutFlutter(page) {
  await page.locator('flt-semantics[role="button"]').first().click()
  const dialog = page.getByRole("region", { name: "Please confirm" })
  await expect(dialog).toContainText(SIGN_OUT_QUESTION)
  return dialog
}

test("Flutter web remote shell: signing out asks first, and No keeps Home", async ({ page }) => {
  await signInFlutter(page, "jroe")
  await expect(page.getByText("Jane Roe")).toBeVisible()

  const dialog = await signOutFlutter(page)
  await dialog.getByRole("button", { name: "No" }).click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByText("Jane Roe")).toBeVisible()
  await expect(page.getByRole("button", { name: /^2GB Flash Drive/ })).toBeVisible()
})

test("Flutter web remote shell: signing out asks first, and Yes returns to the sign-in", async ({ page }) => {
  await signInFlutter(page, "jroe")
  await expect(page.getByText("Jane Roe")).toBeVisible()

  const dialog = await signOutFlutter(page)
  await dialog.getByRole("button", { name: "Yes" }).click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible()
  await expect(page.getByText("Jane Roe")).toHaveCount(0)
})

// A cart row's buttons are icons with no label: minus, plus and remove, in that order.
test("Flutter web remote shell: removing a cart item asks first; No keeps it, Yes removes it", async ({ page }) => {
  await signInFlutter(page, "jroe")
  await page.getByRole("button", { name: /^2GB Flash Drive/ }).click()
  await page.getByRole("button", { name: "Add to Cart" }).click()
  const cart = page.getByRole("group").filter({ hasText: "Your selected products" })
  await expect(cart).toContainText("2GB Flash Drive")
  const remove = cart.getByRole("button").nth(2)

  const dialog = page.getByRole("region", { name: "Please confirm" })
  await remove.click()
  await expect(dialog).toContainText("Remove 2GB Flash Drive from the cart?")
  await dialog.getByRole("button", { name: "No" }).click()
  await expect(dialog).toHaveCount(0)
  await expect(cart).toContainText("2GB Flash Drive")

  await remove.click()
  await expect(dialog).toContainText("Remove 2GB Flash Drive from the cart?")
  await dialog.getByRole("button", { name: "Yes" }).click()
  await expect(dialog).toHaveCount(0)
  await expect(page.getByRole("button", { name: "Cart 0" })).toBeVisible()
  await expect(page.getByRole("button", { name: "Checkout" })).toHaveCount(0)
})

// :: The key the web frontends encrypt the secure storage with (IndexedDB) is the origin's, and the sign-in's
// persistent token is stored with it: a page opened after a sign-in comes back signed in by itself. In teavm.web two
// pages also open at once first, with no key yet: they keep one of the keys they make. The remote shells open their
// pages one after the other: two pages that load at the same instant may take the same session id from the app_id
// cookie, and one of them is then told it was opened in another tab.

async function flutterSemantics(page) {
  await page.locator("flt-semantics-placeholder").waitFor({ state: "attached" })
  await page.evaluate(() => document.querySelector("flt-semantics-placeholder").click())
}

for (const shell of [
  {
    name: "React",
    path: "/remote.shell.react/",
    ready: (page) => expect(page.getByRole("button", { name: "Sign in" })).toBeVisible(),
    signIn: (page) => signInReact(page, "jdoe"),
    home: (page) => expect(page.getByText("John Doe")).toBeVisible(),
  },
  {
    name: "TeaVM remote shell",
    path: "/remote.shell.teavm/",
    ready: expectSwcSignIn,
    signIn: (page) => signInSwc(page, "jdoe"),
    home: (page) => expect(page.getByText("John Doe")).toBeVisible(),
  },
  {
    name: "teavm.web",
    path: "/teavm.web/",
    atOnce: true,
    ready: expectSwcSignIn,
    signIn: (page) => signInSwc(page, "jdoe"),
    home: (page) => expect(page.getByText("John Doe")).toBeVisible(),
  },
  {
    name: "Flutter web remote shell",
    path: "/remote.shell.flutter/",
    ready: async (page) => {
      await flutterSemantics(page)
      await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible()
    },
    signIn: (page) => signInFlutter(page, "jdoe"),
    home: (page) => expect(page.getByText("John Doe")).toBeVisible(),
    opened: flutterSemantics,
  },
]) {
  const title = shell.atOnce
    ? `${shell.name}: two pages that open at once share the storage key; a later page resumes the sign-in`
    : `${shell.name}: a page opened after a sign-in resumes it`
  test(title, async ({ context }) => {
    const first = await context.newPage()
    if (shell.atOnce) {
      const second = await context.newPage()
      await Promise.all([first.goto(shell.path), second.goto(shell.path)])
      await Promise.all([shell.ready(first), shell.ready(second)])
    } else {
      await first.goto(shell.path)
      await shell.ready(first)
    }

    await shell.signIn(first)
    await shell.home(first)

    const later = await context.newPage()
    await later.goto(shell.path)
    await shell.opened?.(later)
    await shell.home(later)
  })
}

