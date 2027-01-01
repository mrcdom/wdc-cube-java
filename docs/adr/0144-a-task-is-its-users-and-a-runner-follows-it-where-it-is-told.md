# 0144. A task is its user's, and a runner follows it where it is told

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0116](0116-a-long-action-reports-how-far-it-got-to-its-caller.md) and [0125](0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md); amended by [0147](0147-a-task-past-its-time-counts-for-no-one.md)

## Context

Some cases of the tasks over REST and of the sort terms came out wrong:

- The limit of four tasks was per owner, the user and the client id. A user who sent another `X-Client-Id` with each request ran as many as it wanted. A task done counted no more, though its answer stayed kept until read, and nothing bounded the tasks in all.
- A public action's task was followed with the token of whoever looked, so a client that signed in meanwhile lost its task.
- Once the server closed, a task could still start, and one running went on with nobody to answer.
- `HttpActionRunner` asked for a task even when its sink listened to nobody, looked first only after a whole interval, built the task's address itself instead of reading `Location`, gave up at the first `429` or `503` of a look, and left the task kept when it stopped by any way but `wanted()`.
- A sort term with spaces around it read over the API, though the contract's pattern refuses it, and an event took any number of terms.

## Decision

- **A task is its user's.** A signed-in user holds at most four tasks (`ApiTasks.KEPT_PER_USER`), whatever client ids it gives: one running, or done with its answer not yet read. Without a user the owner is the client, as before. A fifth is `429` with `Retry-After: 1`, and so is one past 10,000 tasks in all (`MAX_TASKS`).
- **A public action's task is its client's.** It is followed by its client id alone; the token of the look is not read.
- **Once closed, no task.** `ApiTasks.close()` refuses a new task with `503 api.UNAVAILABLE`, tells every running one it is no longer wanted, and waits for them up to 5 s. A task the scheduler refuses is `503` too.
- **The runner asks only when someone listens, and follows where it is told.** A sink tells whether anyone listens (`ProgressSink.listens()`, `true` by default; the empty sink's `false`), and without a listener the action runs with no task. The runner looks first 50 ms after the start, then every interval; it follows the `Location` header from where the tasks' route begins, since its transport holds the server and the API's base, or else `/tasks/<id>`; a look refused with `429` or `503` is asked again after its `Retry-After`, at most 30 s, five times in a row at most; and it sends the `DELETE` on any exit without the answer.
- **A term over the API is written exactly.** `SortTerm.ofWire` refuses a term with spaces around it, as the contract's pattern does; the address still strips them (`ofCode`), since a person types it. An event's terms are stripped and at most 16 (`FormParam.MAX_SORT_TERMS`); more is the client's mistake.

## Consequences

- A client cannot hold more tasks by changing its id, and an answer not yet read still holds its place.
- The clean-up of a server ends the tasks it runs instead of leaving them past it.
- A short action that reports answers in about 50 ms over REST, not a whole interval later.
- A proxy that moves the tasks' route is followed through `Location`.
