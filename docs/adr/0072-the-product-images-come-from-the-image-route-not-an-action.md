# 0072. The product images come from the image route, not an action

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

A product's image had two ways out of the backend: the image route, `GET /image/product/{productId}.png`, which a page points an `<img>` at, with its own content type, `ETag` and `304`; and an action, `ProductImageQuery` (`GET /api/products/{productId}/image`), kept for the SWT and Vaadin views, which read the images through the store's actions in the process or over HTTP ([ADR 0065](0065-the-api-refuses-what-it-documents-and-keeps-its-secret-in-a-file-of-its-own.md)). Two routes for the same bytes is two things to keep right, and the action answered the whole image on every use, with no `ETag`.

## Decision

- **The `ProductImageQuery` action is removed**, with its implementation; the API answers no image. `docs/openapi.json` documents the image route alone.
- **A view away from the server reads the image route, as a browser does.** The SWT remote shell asks `GET /image/product/{productId}.png` with the `ETag` it keeps for each image (`If-None-Match`): `200` brings the image and its new `ETag`, `304` answers the bytes kept, `204` (no image) and `404` (no such product) are no image.
- **A view in the server's process reads where the route reads.** The SWT desktop application and Vaadin hold the repositories and no HTTP route of their own: they read `ProductRepository.fetchImage`, the same source as the route, and its cache of images.
- `ProductImageCache` of the SWT views takes a `Source` of images, and each application gives the one that fits it.

## Consequences

- One way out for an image over the network; the SWT remote shell revalidates as a browser does, and gets no bytes when nothing changed.
- The in-process views do not go through the action's checks, which only said that an image is public: there is nothing to check.
- The part of ADR 0065 that kept the action no longer holds.
