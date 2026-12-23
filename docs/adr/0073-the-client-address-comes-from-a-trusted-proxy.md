# 0073. The client's address comes from a trusted proxy

- **Date:** 2026-12-23
- **Status:** Accepted

## Context

Behind a proxy, every connection comes from the proxy's address. The proxy tells the client's in `X-Real-IP`, which it overwrites. The server read the address in three ways:

- **The remote views' host** believed `X-Real-IP` from any socket (`JavalinWebSocketConnection`), and Vaadin from any request. A client that talks to the server directly, with no proxy in between, sets the header to whatever it likes.
- **The REST** never read the header: `ctx.ip()` was the connection's address. Behind the compose setup's nginx, every client counted as the proxy in the sign-in's per-address limit (`AddressRateLimit`), and the setup turned that limit off.
- **The sign-in of a remote view** was not counted per address at all: an action run inside the server got no address ([ADR 0046](0046-the-client-side-holds-no-server-code.md)).

## Decision

**The header is believed only on a connection from a trusted proxy.** `TrustedProxies` (`framework-commons`) holds the list: addresses (`10.0.0.5`, `::1`) and CIDR ranges (`172.30.0.0/24`, `fd00::/8`). Host names are refused, since resolving them asks the DNS: an IPv4 address is four decimal octets, parsed by hand, and only text with a `:` goes to `InetAddress`, as an IPv6 literal. Nothing in `TrustedProxies` asks the DNS. `clientAddress(peer, realIp)` is `realIp` when `peer` is in the list and the header holds a literal address, and `peer` otherwise. Either comes without an IPv6 address's brackets (`[::1]` is `::1`), so a client has the same address over REST and on a socket. An empty list believes no header.

- **The REST:** `ClientAddress.install(config, proxies)` (`framework-api-server`, `javalin`) makes `ctx.ip()` the client's address on every route, through Javalin's `contextResolver.ip`. What counts per address (`ApiContext.clientAddress`, the sign-in's limit) sees the client.
- **The remote views' host:** `RemoteHostModule` and `DispatcherController` take the list and hand it to each socket's `JavalinWebSocketConnection`, which reads its client's address with it once, as the socket opens. Without a list, the header is not believed.
- **The remote sign-in counts per address.** `LocalActionRunner` takes a `clientAddress`, asked at each call (`null` by default). The Store's application gives its runner its client's address (`StoreApplication.getClientAddress`): a remote view's session's, the attached socket's or the last one's after it closed (`RemoteApplicationSupport.getClientAddress`), so a sign-in that ends after its page went away still counts. Its challenge, sign-in, resume and renewal count against the same limit as those over REST. A session that never had a socket with a known address has none, and the SWT desktop application, which is its own client, has none: nothing is counted for them.
- **Vaadin** believes `X-Real-IP` only from the same list, read at its start.
- **The Store:** `[server] trustedProxies` in `config/application.toml`, empty by default; an entry that is no address or range stops the start. The compose setup fixes its network's range (`172.30.0.0/24`) and nginx's address in it (`172.30.0.10`), and lists only that address (`STORE_TRUSTED_PROXIES`): the range would include its gateway, and the backends' direct ports come in through it.

## Consequences

- A client that talks to the server directly cannot pick its address, on the REST, the remote views or Vaadin. Before, on the remote views and Vaadin, it could.
- Behind a listed proxy, the per-address limit sees each client. The compose setup still turns it off and limits at nginx, which sees both instances' traffic.
- A deployment whose proxy is not listed loses the client's address on the remote views and Vaadin: it sees the proxy's, as the REST already did.
- The remote views' sign-ins now meet the per-address limit, their resume and renewal too: many pages behind one NAT, signing in within the same minute, share one count and may get a 429. The REST already had this.
- A link-local IPv6 address with a zone (`fe80::1%eth0`) cannot be listed, nor told in the header.
- The same framework on another platform takes the same list, believed by its REST and its remote host alike, and counts the remote sign-in by the session's client address.
