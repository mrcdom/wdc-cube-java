// The styles' selectors (ADR 0122): every class a stylesheet defines is in a sel, every class a sel names is in a
// stylesheet, and the sources name classes only through the sels. A module's key that hides a global one is a type
// error (moduleSel), so the typecheck guards that.
import { test } from "node:test"
import assert from "node:assert/strict"
import { readdirSync, readFileSync } from "node:fs"
import { join, relative } from "node:path"
import { fileURLToPath } from "node:url"
import { compile } from "sass"

const root = fileURLToPath(new URL("../src", import.meta.url))

// the classes others put on the page: the icon font (Bootstrap Icons)
const external = (name) => name === "bi" || name.startsWith("bi-")

function filesOf(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) return entry.name === "generated" ? [] : filesOf(path)
    return [path]
  })
}

const files = filesOf(root)
const name = (file) => relative(root, file)
const isSel = (file) => file.endsWith("-sel.ts")

/** The classes in a stylesheet's selectors, compiled (the declarations and the at-rules' preludes left out). */
function classesOf(css) {
  const preludes = [...css.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/(?:^|[{};])\s*([^{};@]+)\{/g)].map((m) => m[1])
  return preludes.flatMap((prelude) =>
    [...prelude.replace(/\[[^\]]*\]/g, "").matchAll(/\.(-?[_a-zA-Z][\w-]*)/g)].map((m) => m[1]),
  )
}

// the sheets a page links or a sel imports; a partial (_x.scss) comes in through one of them
const sheets = files.filter((file) => file.endsWith(".scss") && !file.split("/").pop().startsWith("_"))
const defined = new Map()
for (const file of sheets) {
  for (const cls of classesOf(compile(file).css)) if (!defined.has(cls)) defined.set(cls, name(file))
}

// a sel is a literal map: key: "class"
const named = new Map()
for (const file of files.filter(isSel)) {
  for (const m of readFileSync(file, "utf8").matchAll(/^\s*\w+:\s*"([^"]+)"/gm)) named.set(m[1], name(file))
}

const sources = files.filter((file) => /\.tsx?$/.test(file) && !isSel(file))

test("every class of the stylesheets is in a sel", () => {
  const missing = [...defined].filter(([cls]) => !named.has(cls)).map(([cls, file]) => `${file}: ${cls}`)
  assert.deepEqual(missing, [])
})

test("every class of a sel is in a stylesheet", () => {
  const missing = [...named].filter(([cls]) => !defined.has(cls)).map(([cls, file]) => `${file}: ${cls}`)
  assert.deepEqual(missing, [])
})

test("the sources name classes only through the sels, and only the sels load the stylesheets", () => {
  const offending = sources.flatMap((file) => {
    const text = readFileSync(file, "utf8")
    const literals = [...text.matchAll(/className=["']([^"']*)["']/g)].flatMap((m) => m[1].split(/\s+/))
    return [
      ...[...text.matchAll(/(?<!from\s)["'`](wdc-[a-z][\w-]*)/g)].map((m) => `${name(file)}: ${m[1]}`),
      ...literals.filter((cls) => cls && !external(cls)).map((cls) => `${name(file)}: ${cls}`),
      ...[...text.matchAll(/^import\s+["'][^"']+\.s?css["']/gm)].map((m) => `${name(file)}: ${m[0]}`),
    ]
  })
  assert.deepEqual(offending, [])
})
