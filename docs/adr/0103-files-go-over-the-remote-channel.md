# 0103. Files go over the remote channel

- **Date:** 2026-12-25
- **Status:** Accepted

## Context

A presenter that takes a file from the user (an image, an attachment, an import) or hands one to them (an export, a stored document) had no way to do it. The remote channel carried only form values and scopes; a view that needed a file had to call some route of its own, outside the session, its authority and its turn.

Two things decide the design:

- **The presenter decides, not the client.** What the client says of a file (its name, size, type) is a claim. The presenter must be able to refuse a file before reading it, and to read no more than it accepts. The server judges the bytes it reads.
- **One connection, one session.** A route of its own would need its own authority (a ticket, a cookie) and its own routing to the instance that holds the session. The connection already proves who the client is, and already reaches that instance.

## Decision

**Upload: the event tells what the file is, and the presenter asks for its bytes.**

- A scope declares the files an event carries: `FormParam.files(name)` or `FormParam.file(name)`. The presenter gets each as a `ChosenFile(id, name, size, type)`: the id is the client's, and the rest is the client's claim.
- The presenter reads a file with `app.clientFile(file, limit)`, or its first bytes with `app.clientFileHead(file, n)`. Each gives a `ThrowingSupplier<byte[]>` that is waited on off the turn of the actions, in a `Delivery`, never in an event.
- The read fails with a `ClientFileException`, whose reason is `TOO_LARGE`, `UNREADABLE`, `GONE` or `UNSUPPORTED`. A client that lies about the size is cut at the limit.
- **On the wire:**
  - the host's message carries `"fileRequests": [{"request", "id", "limit", "head"?}]`;
  - the client answers in binary WebSocket frames on the same connection: four bytes (big-endian) with the length of a JSON header, the header, then the bytes;
  - the header is `{"request", "last"}` for a piece and `{"request", "failed"}` for a refusal; a `"last"` that is there and is no JSON boolean drops the frame;
  - pieces are 32 KiB, under the server's limit for a binary message;
  - the client answers at once, also while it holds a pending message;
  - a read waits 30 s at most without a piece of any file of the session: the client sends the files one after another, so a piece of one keeps alive the reads waiting behind it.
- A client forgets a file once it sends it whole. A local host (Vaadin, SWT, teavm.web) keeps the file itself, with `app.keepClientFile(name, type, size, content)`.

**Download: the presenter offers a file, and the host gives it a short-lived signed address.**

- `Download.of(name, type, bytes)` holds a file the presenter builds. `Download.of(name, type, supplier)` holds a stored file, read only when it is fetched. `.inline()` makes it open instead of being saved.
- A plain `Prop<Download>` (or a list of them) is a link the user follows. A `downloadProp()` is a file to save at once: it empties itself when its file is fetched, so it never saves twice, also after a reconnection. The remote host marks it fetched once the body of its address is written whole, as an action; a local view takes its file while drawing, with `setSilently(null)`, like any one-time notice.
- **The remote host:**
  - sends a download as `{"name", "type", "url", "inline"?}`;
  - the url is relative to the session's dispatcher address: `download/<id>?exp=<s>&sig=<hmac>`;
  - the signature is the host's address signature, for the purpose `download`, over the session id, the download id and the expiry;
  - an address lives one hour, and a session offers at most 100;
  - the answer is `Content-Disposition: attachment` (or `inline`), `X-Content-Type-Options: nosniff`, `Content-Security-Policy: sandbox; default-src 'none'` and `Cache-Control: no-cache, no-store`.
- **Routing:** the address sits under `/dispatcher/<sessionId>/`, so the routing that sends a session's socket to its instance sends its downloads there too.
- **A local host** turns the value into what it serves: a stream resource in Vaadin, a file saved where the user says in SWT, a Blob link in teavm.web.

**The view contract** types an upload's sender by each client's own file: `File` in TypeScript, `ClientFile` in Dart, and the client's chosen object in Java (a `Path`, a `File` or bytes on the JVM, a `Cn1ClientFiles.Chosen` in Codename One, a browser `File` in TeaVM). The generated Java `EventSink` gains `chooseFiles`.

**The Store:**

- an administrator or a manager replaces a product's image: `ProductImageUpdate` (`PUT /products/{productId}/image`, roles ADMIN or MANAGER), judged by its bytes (PNG or JPEG, at most 2 MB). The backend takes a request body as large as that image in Base64 (`BackendServer.MAX_REQUEST_SIZE`), and so does the compose setup's nginx. The image's address stays the same, so the product scope counts the replacements (`imageVersion`) and the views fetch it again with `?v=<n>`, which the route ignores;
- a receipt can be downloaded as a text file in the user's language.

## Consequences

- A presenter refuses a file by what the client says, before any byte travels. It reads at most what it accepts, and its answer comes in a turn of its own.
- Files share the connection's proof and its instance: there is no new route that needs authority or routing of its own.
- A file being read blocks no turn of the actions. A read whose connection drops fails, and the presenter's failure handler gets it.
- Conformance fixtures `host/13-client-files.json`, `host/14-downloads.json` and `client/27-client-files.json`.
