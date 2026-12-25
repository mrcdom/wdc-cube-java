import { IDBFactory } from "fake-indexeddb"
import "fake-indexeddb/auto"

import { beforeEach, describe, expect, test, vi } from "vitest"

/** A `Storage` in memory, which two pages of one origin share like `localStorage`. */
class MemoryStorage implements Storage {
  private readonly data = new Map<string, string>()
  get length() {
    return this.data.size
  }
  clear() {
    this.data.clear()
  }
  getItem(key: string) {
    return this.data.get(key) ?? null
  }
  key(index: number) {
    return [...this.data.keys()][index] ?? null
  }
  removeItem(key: string) {
    this.data.delete(key)
  }
  setItem(key: string, value: string) {
    this.data.set(key, value)
  }
}

/** The storage as a page that just loaded has it: the module loaded anew, its key not opened yet. */
async function newPage(storage: Storage) {
  vi.resetModules()
  const { EncryptedLocalStorage } = await import("../src/EncryptedLocalStorage")
  return new EncryptedLocalStorage("", storage)
}

/** Waits for the values set to be encrypted and stored. */
async function stored(storage: Storage, count: number) {
  await vi.waitFor(() => expect(storage.length).toBe(count), { timeout: 5000 })
}

describe("EncryptedLocalStorage", () => {
  beforeEach(() => {
    // an origin with no key yet
    globalThis.indexedDB = new IDBFactory()
  })

  test("two pages that make the key at once keep one: what either stores, a later page reads", async () => {
    const shared = new MemoryStorage()
    const first = await newPage(shared)
    const second = await newPage(shared)
    await Promise.all([first.initialize(), second.initialize()])

    first.set("a", "from the first")
    second.set("b", "from the second")
    await stored(shared, 2)

    const later = await newPage(shared)
    await later.initialize()
    expect(later.get("a")).toBe("from the first")
    expect(later.get("b")).toBe("from the second")
  })

  test("a page loaded after the key was made uses it", async () => {
    const shared = new MemoryStorage()
    const first = await newPage(shared)
    await first.initialize()
    first.set("a", "kept")
    await stored(shared, 1)

    const later = await newPage(shared)
    await later.initialize()
    expect(later.get("a")).toBe("kept")
  })

  test("an entry that does not decipher is removed", async () => {
    const shared = new MemoryStorage()
    shared.setItem("sec.lost", "bm90IGEgY2lwaGVy")
    const page = await newPage(shared)
    await page.initialize()

    expect(page.get("lost")).toBeNull()
    expect(shared.getItem("sec.lost")).toBeNull()
  })

  test("what is written while the stored values are read wins over them", async () => {
    const shared = new MemoryStorage()
    const first = await newPage(shared)
    await first.initialize()
    first.set("a", "old")
    first.set("b", "gone")
    await stored(shared, 2)

    const later = await newPage(shared)
    const reading = later.initialize()
    later.set("a", "new")
    later.remove("b")
    await reading

    expect(later.get("a")).toBe("new")
    expect(later.get("b")).toBeNull()
  })

  test("a value set before the key opened is written once it opens, and a later page reads it", async () => {
    const shared = new MemoryStorage()
    const page = await newPage(shared)
    const opening = page.initialize()
    page.set("early", "before the key")
    page.set("empty", "")
    await opening
    await stored(shared, 2)

    const later = await newPage(shared)
    await later.initialize()
    expect(later.get("early")).toBe("before the key")
    expect(later.get("empty")).toBe("")
  })

  test("without IndexedDB, the values are kept in memory only", async () => {
    const shared = new MemoryStorage()
    // a browser without IndexedDB
    Reflect.deleteProperty(globalThis, "indexedDB")
    const page = await newPage(shared)
    await page.initialize()

    page.set("a", "in memory")
    expect(page.get("a")).toBe("in memory")
    expect(shared.length).toBe(0)
  })
})
