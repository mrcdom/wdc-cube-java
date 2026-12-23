# 0070. The first message on a connection answers the hello

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

A remote client takes the first message on a connection as the host's answer to its handshake. The clients checked that answer differently:

- the React bridge closed the connection when the answer had no `serverKey` or another `protocol`, and took a missing `requestId` as `-1`;
- the Flutter bridge took such an answer as a refusal of its version, and stopped as out of date for good;
- the Java client and the Codename One shell did not check it: with no key, they went on and sent their requests on a connection that could not secure them.

The host's answer always carries the three: its key, the version and the last request it ran.

## Decision

The first message on a connection answers the hello only when it has a `serverKey`, `"protocol": 2` and a numeric `requestId`. Any other closes the connection, with nothing sent on it, and the client connects again as after a drop, with the longer wait of another failed attempt. Only the host's refusal of the version (`"error": "unsupported-protocol"`) makes the client out of date. Every client does the same: the React, Flutter and TeaVM bridges, the Java client and the Codename One shell.

The conformance fixture `client/21-a-first-message-that-answers-no-handshake.json` checks it; `client/22` and `client/23` check a view the host releases while it is on screen and one that leaves the screen without being released. Their runners mount and unmount views (`mount`, `unmount`); the Java client has no screen of its own and skips `client/22`: what is on screen is its technology's, which lets go of a released view itself.

## Consequences

- A connection that reaches something that is not the host (a proxy's page, another service) is tried again, instead of stopping the page or sending requests on it.
- The bridges' unit tests answer the handshake as the host does, with its `requestId`.
