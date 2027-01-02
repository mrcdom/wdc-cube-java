# 0172. A deployed file is served whatever its extension, unless it is hidden

- **Date:** 2027-01-02
- **Status:** Accepted

## Context

The backend sends an address of a client (`/<context>/some/place`) to the context's page. That happens before the static files are looked at, and it told a file from an address by a list of extensions in the code. A deployed file with any other extension was never served: it was redirected (302) to the page. `teavm.web`'s `favicon.ico` met this, and so did the `.bin` and `.frag` assets Flutter's web build publishes. Nothing in the log but a debug line said so.

The list failed the other way too. A hidden file with a listed extension, as `.git/settings.json`, left in a context's folder by accident, was served.

## Decision

**Every path that is a file of a deployed context is left to the static files**, whatever its extension. The path is looked for under `deployment/`, each of its names decoded on its own.

- **A hidden file is not served**, whatever its extension and the folders above it: a path inside a context with a name that starts with a dot goes to the page. This is a step of its own, ahead of the page's redirect and of the static files, because the redirect leaves alone a path with `/api/` or `/dispatcher/` in it, as `.git/api/data.json`.
- **A path with an encoded slash or an empty name is no file's.** It is an address of the client's, and goes to the page.
- **A file whose type the server does not know is `application/octet-stream`**, not the API's default, JSON. A web manifest is `application/manifest+json`.

The list of extensions stays for one purpose: a missing file with one of them (a script, a style, an image) is answered 404, not with the page.

## Consequences

- A client publishes any file but a hidden one, and the server needs no change for it. Whatever a deploy copies into a context's folder is public.
- A missing file whose extension is not in the list still goes to the page, as an address of the client does.
- The file system is asked once for each path that reaches this check, which a file with a listed extension does not.
- The tests are in `DeployedFilesTest`.

## Alternatives considered

- **More extensions in the list.** The next one left out would fail the same way.
- **The page's redirect after the static files.** It is a handler that runs before them. One for every 404 would also see the refusals of the API and of the remote host.
- **The servlet's decoded path (`getPathInfo()`).** It throws for an encoded slash or percent sign, which would be a 500.
