# 0115. An address's parameters come in the order of the path

- **Date:** 2026-12-27
- **Status:** Accepted

## Context

An address is built by asking the presenters alive to publish what they show (`CubeApplication.publishParameters`, through `newIntent`, which every keys class built without an intent and every host that writes the address uses). They were asked in the order the map of the presenters gave them: a `ConcurrentHashMap` keyed by place ids, which a global counter hands out as the places are created. `CubeIntent` keeps its parameters in the order they are set. So the same screen got its parameters in an order that depended on how many places the application declares and on the order the JVM loaded their keys classes: `pets-detail?pe-species=dog&pf-pet=279` in one run, `pets-detail?pf-pet=279&pe-species=dog` in another.

The address is compared as text: by a test that asserts where a step leads, by a bookmark, and by the history's step back onto the entry before (ADRs 0102, 0114). Two orders for one screen break all three.

## Decision

- **The presenters publish from the root down.** `publishParameters` walks the last place's path, root to deepest, and asks each presenter alive on it. Each one's parameters come in the order it writes them. A presenter alive off that path, which an accepted navigation never leaves, comes after, by its place's id.
- **The map stays as it is.** Its order is no one's contract. The path is what decides, so a host that brings its own map (`CubeApplication(places, presenterMaps)`) gets the same address.
- **Every host gets it from `newIntent`.** The remote host, teavm.web, Vaadin and `TestHost` already build the address with it. The SWT host stops asking the presenters a second time, in the map's order, after `newIntent`.

## Consequences

- One screen, one address, in every session and every test run: an application test can assert the address, and the history's comparisons hold.
- `AddressOrderTest` creates places until the ids fall in a hash map's buckets out of the path's order, and checks the address. It fails with the map's order.
