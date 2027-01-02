# 0170. The way back of a failed navigation gives up no load

- **Date:** 2027-01-01
- **Status:** Accepted; amends [0168](0168-a-failed-navigation-leaves-a-load-on-its-way.md)

## Context

When a navigation fails, the presenters and the children it made are released before the props come back. What a `release()` asks with `afterCommit` runs at once by then, so that a timer it started is stopped. A `Delivery` followed the same rule: a presenter made by the failed navigation that, in its `release()`, cancelled or started a load of a presenter that stays gave up the load on its way. The screen came back still "loading", with nothing left to end the wait.

An `UndoProbe` undoes every navigation once, so under a probe this happened in navigations that were then accepted.

## Decision

**On the way back of a failed navigation, a start or a cancel of a `Delivery` does nothing.** The deliveries of the presenters that stay are as they were before the navigation, and those of the presenters that leave answer to nobody already.

`afterCommit` keeps running at once there: what it stops is outside the props, and its presenter is leaving.

## Consequences

- A failed navigation leaves every delivery as it was, whatever its presenters do as they leave.
- The test is `DeliveryTest.whatAFailedNavigationMade_givesUpNoLoad_norStartsOne_asItLeaves`.
