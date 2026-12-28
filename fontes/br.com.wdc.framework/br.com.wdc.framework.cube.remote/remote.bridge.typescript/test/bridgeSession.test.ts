/** The bridge's connection lifecycle around the handshake (protocol version 2), driven through a fake host. */
import { afterEach, beforeEach, expect, test, vi } from "vitest"

import { SessionStorageClientStorage } from "../src/ClientStorage"
import { ScopeCoordinator } from "../src/ScopeCoordinator"
import { FakeWebSocket, HostKeys, hostCipher, hostDecipher, isKeepAlive, waitFor } from "./remoteHost"

const started: ScopeCoordinator[] = []

beforeEach(() => {
  sessionStorage.clear()
  localStorage.clear()
  FakeWebSocket.instances = []
  vi.stubGlobal("WebSocket", FakeWebSocket)
})

afterEach(() => {
  // the sockets first: a socket that closes makes its page reconnect, which the controller's close then stops
  for (const socket of FakeWebSocket.instances) {
    socket.hostClose(1000)
  }
  for (const app of started.splice(0)) {
    app.onStop()
    app.reconnectController.close()
  }
  vi.unstubAllGlobals()
})

function newApp() {
  const app = new ScopeCoordinator("~bs:")
  started.push(app)
  return app
}

/** Opens a connection to the host and answers its handshake; returns the connection key. */
async function connect(app: ScopeCoordinator, socket: FakeWebSocket) {
  socket.hostOpen()
  const hello = await waitFor(() => socket.sent[0])
  expect(socket.sent).toHaveLength(1)
  const host = new HostKeys()
  const key = host.deriveKey(hello.clientKey as string, app.id)
  socket.hostSend({ requestId: hello.requestId, protocol: 3, serverKey: host.serverKey })
  return key
}

const sentAfterHandshake = (socket: FakeWebSocket) => socket.sent.slice(1).filter((message) => !isKeepAlive(message))

test("requests made before the handshake answer wait, and go out after it in order", async () => {
  const app = newApp()
  app.onStart() // the route (event -1) is the first request
  const socket = await waitFor(() => FakeWebSocket.latest())

  app.setFormField("aaaaaaaaaaaa:1", "p.x", 1)
  app.submit("aaaaaaaaaaaa:1", 3)
  socket.hostOpen()
  app.setFormField("aaaaaaaaaaaa:1", "p.y", 2)
  app.submit("aaaaaaaaaaaa:1", 4)
  await new Promise((resolve) => setTimeout(resolve, 50))
  expect(socket.sent.map((message) => Object.keys(message).sort())).toEqual([
    ["appId", "clientKey", "newPage", "path", "protocol", "requestId"],
  ])
  expect(socket.sent[0]).toMatchObject({ requestId: -1, newPage: true, protocol: 3 })

  const hello = socket.sent[0]
  const host = new HostKeys()
  host.deriveKey(hello.clientKey as string, app.id)
  socket.hostSend({ requestId: hello.requestId, protocol: 3, serverKey: host.serverKey })

  const [first] = await waitFor(() => (sentAfterHandshake(socket).length > 0 ? sentAfterHandshake(socket) : null))
  expect(first.event).toEqual(["7b32e816a191:0:-1", "aaaaaaaaaaaa:1:3", "aaaaaaaaaaaa:1:4"])
  expect(first["aaaaaaaaaaaa:1"]).toEqual({ "p.x": 1, "p.y": 2 })
  expect(first.protocol).toBeUndefined()
})

test("a value ciphered before the handshake waits for the connection key", async () => {
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())

  let ciphered: string | null = null
  void app.dataSecurity.b64Cipher("s3cret").then((value) => (ciphered = value))
  await new Promise((resolve) => setTimeout(resolve, 20))
  expect(ciphered).toBeNull()

  const key = await connect(app, socket)
  const value = await waitFor(() => ciphered)
  expect(hostDecipher(key, value)).toBe("s3cret")
})

test("a reconnection agrees on a new key, and the storage of its first message is ciphered with it", async () => {
  const app = newApp()
  app.onStart()
  const first = await waitFor(() => FakeWebSocket.latest())
  const firstKey = await connect(app, first)
  await waitFor(() => sentAfterHandshake(first).length > 0)

  first.hostSend({ storage: { persistent: { token: hostCipher(firstKey, "t-1") } } })
  await waitFor(() => app.persistentStore.get("token") === "t-1")

  first.hostClose(1006)
  app.connect()
  const second = await waitFor(() => (FakeWebSocket.instances.length === 2 ? FakeWebSocket.latest() : null))
  const secondKey = await connect(app, second)
  expect(secondKey.equals(firstKey)).toBe(false)

  const [opening] = await waitFor(() => (sentAfterHandshake(second).length > 0 ? sentAfterHandshake(second) : null))
  const storage = opening.storage as Record<string, Record<string, string>>
  expect(hostDecipher(secondKey, storage.persistent.token)).toBe("t-1")
  expect(() => hostDecipher(firstKey, storage.persistent.token)).toThrow()
})

test("a storage value that does not authenticate is refused, the others are kept", async () => {
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  const key = await connect(app, socket)
  await waitFor(() => sentAfterHandshake(socket).length > 0)

  const otherKey = new HostKeys().deriveKey(new HostKeys().serverKey, app.id)
  socket.hostSend({
    storage: { persistent: { forged: hostCipher(otherKey, "x"), good: hostCipher(key, "ok") } },
  })
  await waitFor(() => app.persistentStore.get("good") === "ok")
  expect(app.persistentStore.get("forged")).toBeNull()
})

test("no keep-alive goes out before the handshake answer", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval"] })
  try {
    const app = newApp()
    app.onStart()
    const socket = await waitFor(() => FakeWebSocket.latest())
    socket.hostOpen()
    await waitFor(() => socket.sent[0])
    await vi.advanceTimersByTimeAsync(60_000)
    expect(socket.sent).toHaveLength(1)
    expect(socket.sent[0].protocol).toBe(3)
  } finally {
    vi.useRealTimers()
  }
})

test("a secret sent again after a drop goes out ciphered with the next connection's key", async () => {
  const app = newApp()
  app.onStart()
  const first = await waitFor(() => FakeWebSocket.latest())
  const firstKey = await connect(app, first)
  await waitFor(() => sentAfterHandshake(first).length > 0)

  // the user signs in, and the connection drops before the host answers
  app.setFormField("c677cda52d14:2", "p.userName", "admin")
  app.setSecretFormField("c677cda52d14:2", "p.password", "s3cret")
  expect(app.submit("c677cda52d14:2", 1)).toBe(true)
  await waitFor(() => sentAfterHandshake(first).find((message) => "c677cda52d14:2" in message))
  first.hostClose(1006)

  app.connect()
  const second = await waitFor(() => (FakeWebSocket.instances.length === 2 ? FakeWebSocket.latest() : null))
  const secondKey = await connect(app, second)

  const login = await waitFor(() => sentAfterHandshake(second).find((message) => "c677cda52d14:2" in message))
  const form = login["c677cda52d14:2"] as Record<string, string>
  expect(form["p.userName"]).toBe("admin")
  expect(hostDecipher(secondKey, form["p.password"])).toBe("s3cret")
  expect(() => hostDecipher(firstKey, form["p.password"])).toThrow()
})

test("an event while the connection is down is refused, with what was typed for it", async () => {
  const app = newApp()
  app.onStart()
  const first = await waitFor(() => FakeWebSocket.latest())
  await connect(app, first)
  await waitFor(() => sentAfterHandshake(first).length > 0)

  first.hostClose(1006)
  app.setFormField("c677cda52d14:2", "p.userName", "admin")
  expect(app.submit("c677cda52d14:2", 1)).toBe(false)
  expect(app.submitSilent("c677cda52d14:2", 1)).toBe(false)
  expect(app.formMap).toEqual({})

  app.connect()
  const second = await waitFor(() => (FakeWebSocket.instances.length === 2 ? FakeWebSocket.latest() : null))
  await connect(app, second)
  await waitFor(() => !app.contextExchanger.down) // the handshake's answer is read
  expect(app.submit("c677cda52d14:2", 1)).toBe(true)
  const sent = await waitFor(() =>
    sentAfterHandshake(second).find(
      (message) => "event" in message && (message.event as string[]).includes("c677cda52d14:2:1"),
    ),
  )
  expect(sent["c677cda52d14:2"]).toBeUndefined()
})

test("a secret never goes out as typed", () => {
  const app = newApp()
  app.setSecretFormField("c677cda52d14:2", "p.password", "s3cret")
  expect(() => JSON.stringify(app.formMap)).toThrow()
})

test("a refused session (4001) reloads once; refused again before any handshake, the page is out of date", async () => {
  const reload = vi.fn()
  vi.stubGlobal("location", { ...globalThis.location, reload, hash: "" })

  const app = newApp()
  app.onStart()
  sessionStorage.setItem("app_id", "refused-id")
  const first = await waitFor(() => FakeWebSocket.latest())
  first.hostOpen()
  first.hostClose(4001)
  expect(reload).toHaveBeenCalledTimes(1)
  expect(sessionStorage.getItem("app_id")).toBeNull()
  expect(app.contextExchanger.outdated).toBe(false)

  // the reloaded page: its session is refused too, before any handshake was answered
  app.reconnectController.close()
  FakeWebSocket.instances = []
  const reloaded = newApp()
  reloaded.onStart()
  const second = await waitFor(() => FakeWebSocket.latest())
  second.hostOpen()
  second.hostClose(4001)
  expect(reload).toHaveBeenCalledTimes(1)
  expect(reloaded.contextExchanger.outdated).toBe(true)
})

test("a session taken clears the guard: a later 4001 reloads again", async () => {
  const reload = vi.fn()
  vi.stubGlobal("location", { ...globalThis.location, reload, hash: "" })
  sessionStorage.setItem("app_reloaded_for_session", "1")

  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  await connect(app, socket)
  await waitFor(() => sessionStorage.getItem("app_reloaded_for_session") === null)

  socket.hostClose(4001)
  expect(reload).toHaveBeenCalledTimes(1)
})

test("a session another tab took over (4004) stops this page, says so, and does not reconnect", async () => {
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  await connect(app, socket)

  socket.hostClose(4004)

  expect(app.contextExchanger.outdated).toBe(true)
  const browser = app.viewMap.get("7b32e816a191:0")?.getScope() as Record<string, unknown>
  expect(browser.alertMessage).toEqual({
    id: -1,
    args: ["This page was opened in another tab or window. Reload it to continue here."],
  })
  await new Promise((resolve) => setTimeout(resolve, 100))
  expect(FakeWebSocket.instances).toHaveLength(1)
})

test("what the host says on a connection the bridge let go of already is ignored", async () => {
  const reload = vi.fn()
  vi.stubGlobal("location", { ...globalThis.location, reload, hash: "" })
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  await connect(app, socket)
  socket.onerror?.({}) // the connection dropped: the bridge lets go of it, and reconnects

  socket.onclose?.({ code: 4004 }) // the host closes, late, the one a reconnection replaced
  socket.onclose?.({ code: 4001 })

  expect(app.contextExchanger.outdated).toBe(false)
  expect(reload).not.toHaveBeenCalled()
})

test("a navigation held for its pending loads keeps the page busy, and is applied when they take longer than the hold", async () => {
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  await connect(app, socket)
  await waitFor(() => sentAfterHandshake(socket).length > 0)
  const browser = () => app.viewMap.get("7b32e816a191:0")?.getScope() as Record<string, unknown>
  expect(browser().submitting).toBeFalsy()

  const sentAt = Date.now()
  socket.hostSend({ uri: "home", pending: true, scopes: [{ "#": "aaaaaaaaaaaa:1", name: "A" }] })
  socket.hostSend({ pending: true, scopes: [{ "#": "aaaaaaaaaaaa:1", "~": true, quantity: 1 }] })
  await new Promise((resolve) => setTimeout(resolve, 300))
  expect(app.viewMap.get("aaaaaaaaaaaa:1")).toBeUndefined()
  expect(app.path).not.toBe("home")
  // busy while held, though no request of the user's is waiting: the user does not act on a screen about to go
  expect(browser().submitting).toBe(true)

  await waitFor(() => app.viewMap.get("aaaaaaaaaaaa:1"), 3000)
  expect(Date.now() - sentAt).toBeGreaterThanOrEqual(900)
  expect(app.viewMap.get("aaaaaaaaaaaa:1")!.getScope()).toMatchObject({ name: "A", quantity: 1 })
  expect(app.path).toBe("home")
  expect(browser().submitting).toBe(false)

  // the hold is over: what comes while the loads are still pending is applied at once
  socket.hostSend({ pending: true, scopes: [{ "#": "aaaaaaaaaaaa:1", "~": true, quantity: 2 }] })
  await waitFor(() => app.viewMap.get("aaaaaaaaaaaa:1")!.getScope().quantity === 2)
})

test("what is held when the connection drops is applied, its storage included", async () => {
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  const key = await connect(app, socket)
  await waitFor(() => sentAfterHandshake(socket).length > 0)

  socket.hostSend({
    uri: "home",
    pending: true,
    scopes: [{ "#": "aaaaaaaaaaaa:1", name: "A" }],
    storage: { persistent: { token: hostCipher(key, "t-1") } },
  })
  await new Promise((resolve) => setTimeout(resolve, 100))
  expect(app.viewMap.get("aaaaaaaaaaaa:1")).toBeUndefined()

  socket.hostClose(1006)
  await waitFor(() => app.persistentStore.get("token") === "t-1", 500)
  expect(app.viewMap.get("aaaaaaaaaaaa:1")!.getScope()).toMatchObject({ name: "A" })
  expect(app.path).toBe("home")
})

test("what is held when the session is refused (4001) is applied, and the connection ends as any other", async () => {
  const reload = vi.fn()
  vi.stubGlobal("location", { ...globalThis.location, reload, hash: "" })
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  const key = await connect(app, socket)
  await waitFor(() => sentAfterHandshake(socket).length > 0)

  socket.hostSend({
    uri: "home",
    pending: true,
    scopes: [{ "#": "aaaaaaaaaaaa:1", name: "A" }],
    storage: { persistent: { token: hostCipher(key, "t-1") } },
  })
  await new Promise((resolve) => setTimeout(resolve, 100))
  expect(app.viewMap.get("aaaaaaaaaaaa:1")).toBeUndefined()

  socket.hostClose(4001)
  expect(reload).toHaveBeenCalledTimes(1)
  await waitFor(() => app.persistentStore.get("token") === "t-1", 500)
  expect(app.viewMap.get("aaaaaaaaaaaa:1")!.getScope()).toMatchObject({ name: "A" })
  expect(app.isConnected).toBe(false)
})

test("a refused session (4001) ends the page's busy state, as any other ending of the connection does", async () => {
  const reload = vi.fn()
  vi.stubGlobal("location", { ...globalThis.location, reload, hash: "" })
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  await connect(app, socket)
  await waitFor(() => sentAfterHandshake(socket).length > 0)
  const browser = () => app.viewMap.get("7b32e816a191:0")?.getScope() as Record<string, unknown>

  app.submit("aaaaaaaaaaaa:1", 3) // a request of the user's, never answered: the page shows it is busy
  await waitFor(() => browser().submitting === true, 2000)

  socket.hostClose(4001)
  expect(reload).toHaveBeenCalledTimes(1)
  expect(browser().submitting).toBe(false)
})

test("a plain scope's key with the prefix the secure scope is kept under is refused; the secure scope takes it", () => {
  const app = newApp()
  const warn = vi.spyOn(console, "warn").mockImplementation(() => {})
  const entries = app.decipherStorageDelta({
    session: { "sec.draft": null },
    persistent: { "sec.token": null, theme: null },
    "persistent-secure": { "sec.token": null },
  })
  expect(entries.map((entry) => [entry.key, entry.store === app.persistentStore.secure])).toEqual([
    ["theme", false],
    ["sec.token", true],
  ])
  expect(warn).toHaveBeenCalledTimes(2)
})

test("a tab with no session id asks the host for its own: two pages that start at once get two", async () => {
  const first = newApp()
  sessionStorage.clear() // the other tab's session storage
  const second = newApp()
  first.onStart()
  second.onStart()
  await waitFor(() => FakeWebSocket.instances.length >= 2 || null)

  expect(first.id).not.toBe("")
  expect(second.id).not.toBe("")
  expect(first.id).not.toBe(second.id)
  expect(FakeWebSocket.instances.map((socket) => socket.url)).toEqual([
    expect.stringContaining(`/dispatcher/${first.id}`),
    expect.stringContaining(`/dispatcher/${second.id}`),
  ])
})

/** A `fetch` whose session id answers come only when the test lets them. */
function heldSessionIds() {
  const waiting: (() => void)[] = []
  let ids = 0
  vi.stubGlobal("fetch", (url: string) =>
    String(url).endsWith("/api/session/init")
      ? new Promise<Response>((resolve) =>
          waiting.push(() =>
            resolve(new Response(JSON.stringify({ appId: `held-${++ids}.sig${ids}` }), { status: 200 })),
          ),
        )
      : Promise.resolve(new Response("", { status: 404 })),
  )
  return {
    asked: () => waiting.length,
    answer: async () => {
      waiting.splice(0).forEach((answer) => answer())
      await new Promise((resolve) => setTimeout(resolve, 20))
    },
  }
}

test("a page stopped while its session id is on its way neither connects nor listens to the history when it comes", async () => {
  const host = heldSessionIds()
  const app = newApp()
  app.onStart()
  await waitFor(() => host.asked() === 1 || null)
  const listen = vi.spyOn(globalThis, "addEventListener")

  app.onStop()
  await host.answer()

  expect(app.id).toBe("held-1.sig1")
  expect(FakeWebSocket.instances).toHaveLength(0)
  expect(listen).not.toHaveBeenCalledWith("popstate", expect.anything())
})

test("a connection asked for before the session id comes opens nothing; the start connects once it comes, the id's route in the path and the whole id in the handshake", async () => {
  const host = heldSessionIds()
  const app = newApp()
  app.onStart()
  await waitFor(() => host.asked() === 1 || null)

  app.connect()
  await new Promise((resolve) => setTimeout(resolve, 50))
  expect(FakeWebSocket.instances).toHaveLength(0)

  await host.answer()
  const socket = await waitFor(() => FakeWebSocket.latest())
  expect(socket.url).toMatch(/\/dispatcher\/held-1$/)
  socket.hostOpen()
  const hello = await waitFor(() => socket.sent[0] ?? null)
  expect(hello).toMatchObject({ appId: "held-1.sig1", protocol: 3 })
})

test("a host that answers no session id is told in the console, and asked again", async () => {
  let asked = 0
  vi.stubGlobal("fetch", async () =>
    ++asked === 1
      ? new Response("", { status: 503 })
      : new Response(JSON.stringify({ appId: "second-try" }), { status: 200 }),
  )
  const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined)
  const app = newApp()
  app.onStart()

  await waitFor(() => FakeWebSocket.latest(), 5000)
  expect(warn).toHaveBeenCalledWith("Remote bridge: no session id from the host: HTTP 503")
  expect(app.id).toBe("second-try")
  warn.mockRestore()
})

test("the session scope keeps the bridge's own keys to itself, whatever its namespace", () => {
  sessionStorage.setItem("app_id", "the-tab")
  sessionStorage.setItem("app_reloaded_for_session", "1")
  sessionStorage.setItem("cart", "[]")
  const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined)
  const storage = new SessionStorageClientStorage("")

  expect(storage.all()).toEqual({ cart: "[]" })
  storage.set("app_id", "the-host-says")
  storage.remove("app_reloaded_for_session")

  expect(sessionStorage.getItem("app_id")).toBe("the-tab")
  expect(sessionStorage.getItem("app_reloaded_for_session")).toBe("1")
  expect(warn).toHaveBeenCalledTimes(2)
  warn.mockRestore()
})

test("a session the host could not make (1011) waits longer each time: only an answer after the handshake starts the count over", async () => {
  const app = newApp()
  app.onStart()
  const reconnect = app.reconnectController

  const first = await waitFor(() => FakeWebSocket.latest())
  await connect(app, first)
  first.hostClose(1011)
  expect(reconnect.count).toBe(1)

  app.assureContextExchangerIsConnected()
  const second = await waitFor(() => FakeWebSocket.latest() !== first && FakeWebSocket.latest())
  second.hostOpen()
  reconnect.check() // a tick with the socket open pauses, and keeps the count
  expect(reconnect.count).toBe(1)
  second.hostClose(1011)
  expect(reconnect.count).toBe(2)

  app.assureContextExchangerIsConnected()
  const third = await waitFor(() => FakeWebSocket.latest() !== second && FakeWebSocket.latest())
  await connect(app, third)
  await new Promise((resolve) => setTimeout(resolve, 20))
  expect(reconnect.count).toBe(2)
  third.hostSend({ requestId: 0 })
  await waitFor(() => reconnect.count === 0 || null)
})

test("the keep-alive is a request of its own, the browser view's event 2; the page keeps no request count", async () => {
  const app = newApp()
  app.onStart()
  const socket = await waitFor(() => FakeWebSocket.latest())
  await connect(app, socket)
  const [start] = await waitFor(() => (sentAfterHandshake(socket).length > 0 ? sentAfterHandshake(socket) : null))
  expect(start.requestId).toBe(0)

  app.onKeepAlive()
  const keepAlive = await waitFor(() => socket.sent.find((message) => message.requestId === 1))
  expect(keepAlive).toEqual({ requestId: 1, event: ["7b32e816a191:0:2"] })
  expect(sessionStorage.getItem("req_seq")).toBeNull()
})

test("a handshake that could not be sent does not stop the page: the connection is tried again", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {})
  const app = newApp()
  app.onStart()
  const first = await waitFor(() => FakeWebSocket.latest())
  first.send = () => {
    throw new Error("the socket refused the message")
  }
  first.hostOpen()
  await new Promise((resolve) => setTimeout(resolve, 50))
  expect(app.outdated).toBe(false)

  first.hostClose(1006)
  const second = await waitFor(() => FakeWebSocket.latest() !== first && FakeWebSocket.latest(), 5000)
  await connect(app, second)
  expect(app.outdated).toBe(false)
})

test("a page that stops in the middle of a reconnection alerts why, without the attempt; a later reason changes nothing", async () => {
  const app = newApp()
  app.onStart()
  const first = await waitFor(() => FakeWebSocket.latest())
  await connect(app, first)
  const browser = app.viewMap.get("7b32e816a191:0")!

  first.hostClose(1006)
  expect(browser.getScope()).toHaveProperty("error")

  // the reconnection's socket: another tab took the session over before it opened
  const second = await waitFor(() => FakeWebSocket.latest() !== first && FakeWebSocket.latest(), 5000)
  expect(browser.getScope()).toHaveProperty("error")
  second.hostClose(4004)

  const takenOver = {
    id: -1,
    args: ["This page was opened in another tab or window. Reload it to continue here."],
  }
  expect(app.outdated).toBe(true)
  expect(browser.getScope()).not.toHaveProperty("error")
  expect(browser.getScope().alertMessage).toEqual(takenOver)
  expect(app.reconnectController.reconnectHandler).toBe(0)

  app.stop("outdated")
  expect(browser.getScope().alertMessage).toEqual(takenOver)
  await new Promise((resolve) => setTimeout(resolve, 2500))
  expect(FakeWebSocket.instances).toHaveLength(2)
  expect(browser.getScope()).not.toHaveProperty("error")
})

test("a view the host released is found no more; the browser's view is never dropped", async () => {
  const app = newApp()
  app.applyScopes([{ "#": "aaaaaaaaaaaa:1", name: "A" }])
  expect(app.findView("aaaaaaaaaaaa:1")?.getScope()).toEqual({ "#": "aaaaaaaaaaaa:1", name: "A" })

  app.viewGarbageCollector.released(["aaaaaaaaaaaa:1", "7b32e816a191:0"])
  expect(app.findView("aaaaaaaaaaaa:1")).toBeNull()
  expect(app.findView("7b32e816a191:0")).not.toBeNull()

  app.viewGarbageCollector.mount("7b32e816a191:0")
  app.viewGarbageCollector.released(["7b32e816a191:0"])
  app.viewGarbageCollector.unmount("7b32e816a191:0")
  expect(app.findView("7b32e816a191:0")).not.toBeNull()
})
