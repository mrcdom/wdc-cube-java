/**
 * A product image's address. The address stays the same when the image is replaced: `version` (the product scope's
 * `imageVersion`), once above 0, makes it another address, which the browser fetches again; the route ignores it.
 */
export function productImagePath(itemId: unknown, version?: number) {
  const path = `./image/product/${itemId}.png`
  return version ? `${path}?v=${version}` : path
}
