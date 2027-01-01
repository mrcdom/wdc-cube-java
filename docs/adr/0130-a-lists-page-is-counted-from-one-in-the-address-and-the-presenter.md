# 0130. A list's page is counted from one, in the address and in the presenter

- **Date:** 2026-12-29
- **Status:** Accepted (amended by [0156](0156-a-scope-carries-only-props-and-its-declarations-are-checked-once.md): the address reads digits only); amends [0125](0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md)

## Context

Every paged list wrote its page by hand. The keys read the page with `getParameterAsInteger` and kept it only within bounds of their own, and wrote it only past the first page, so that the first page's address names none. The presenters kept a page asked for within the list's pages, some from below only (a page past the last showed an empty list), and counted the pages of a total as `Math.max(1, (total + size - 1) / size)`. The Store's Home counted its page from 0 in the address: `hm-page=1` was the second page.

The framework's `Page` (`framework.domain.pagination`) is a query's answer, counted from 0, in a module a presentation does not see ([0046](0046-the-client-side-holds-no-server-code.md)).

## Decision

A list's page is counted from 1, as a person counts, in the address and in the presenter.

- **The address**, as an order is ([0125](0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md)): `CubeIntent.setPageParameter(name, page)` writes it, leaving the first page (and any before it) out; `getParameterAsPage(name)` reads it, 1 for none or for a text that is no page (`0`, `-2`, `x`).
- **The pages**, in `framework-commons`, which a presentation sees: `PageCount(total, size)`, with `pages()` (at least one, the empty list's), `clamp(page)` (a page asked kept within them) and `offsetOf(page)` (the row it starts at, for the query's slice).
- **The scope's paging** (the page, the total, the size, an event to change it) stays each list's: a list combines its page with its own filters and order, and its grid is its views'.

```java
// keys
public int page() {
    return intent().getParameterAsPage(P.PAGE);
}

public CustomersKeys withPage(int page) {
    intent().setPageParameter(P.PAGE, page);       // 1 leaves the address
    return this;
}

// presenter
var count = new PageCount(total, PAGE_SIZE);
this.scope.pages.set(count.pages());
this.page = count.clamp(asked);
```

The Store's Home counts its page from 1 in the address (`hm-page=2` is the second page). Its panel, its action and its views still count from 0, as its query does; its keys convert.

## Consequences

- A page past the last is the list's to keep within its pages; the address only refuses what is no page.
- An address of the Store's Home kept before this opens the next page.

## Alternatives considered

- **A pagination segment in the framework** (`PagerScope`: the page, the total, the size, `onPage`): more API, and a view of it in every technology, for values each list already draws its own way.
