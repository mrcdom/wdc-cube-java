# 0078. The TypeScript bridge is the protocol's package and its React side, and it stops once

- **Date:** 2026-12-23
- **Status:** Accepted; its package names replaced by [0099](0099-the-typescript-bridge-has-a-solid-side-and-its-packages-are-named-for-this-port.md)

## Context

A review of 2026-12-23 found the TypeScript bridge shaped differently from the other clients:

- **One package held the protocol and React together.** A web client in another technology could not take the protocol without React, and the Store kept the view base classes (`BaseViewClass`, `BasePanelClass`) the bridge's views are made of.
- **A page stopped by two paths** (`markOutdated` in the exchange, `showOutdated` in the coordinator), each with its own reason, and a stop in the middle of a reconnection left the attempt's timer and count behind it.

## Decision

- **Two packages.** `wdc-cube-remote-bridge` (`remote.bridge.typescript`) is the protocol, with no UI technology: the coordinator, the channel's security, the storage, the codes and the keys the bridge keeps. `wdc-cube-remote-bridge-react` (`remote.bridge.react`) builds on it: the React views, their hook, `BaseViewClass` and `BasePanelClass`, which leave the Store. The protocol's conformance executor runs in the protocol's package. `history` is no longer a peer dependency: the coordinator listens to `popstate` itself.
- **One way to stop: `stop(reason)`,** with `StopReason` `'outdated' | 'takenOver' | 'insecure'`. It ends the exchange, resets the reconnection (its timer, its count and the attempt on the screen) and shows the reason's text in the browser's alert. The first reason stays: a later one changes nothing.

## Consequences

- The Store installs the protocol's package before its own and imports the bridge through its `@root/bridge` shim; CI runs the tests of both packages.
- Tests: a page stopped in the middle of a reconnection shows the reason with no attempt; a second reason does not replace the first; a key pair that cannot be made stops the page (`client/24`), and a handshake that cannot be sent reconnects.
