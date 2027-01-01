# 0116. A long action reports how far it got to its caller

- **Date:** 2026-12-28
- **Status:** Accepted; amended by [0144](0144-a-task-is-its-users-and-a-runner-follows-it-where-it-is-told.md)

## Context

A presenter runs an action off the turn in a `Delivery`, and a `Delivery.reporting` lets that call report how far it got (ADR 0104). That covers a wait the presentation does itself. It does not cover the work of the action: inside `ApiImpl.run` the implementation had no way to tell its caller anything before its answer. A long action, such as an import that reads and writes every row of a file, looked to the screen like one silent step. The only way out was to split the work into one action per batch and report between them, which moves the action's rules (one transaction, the whole file's validation) into the presentation.

The caller is in the same process when the presenter runs on the server (the remote views, Vaadin, SWT), and across REST when it does not (teavm.web, any HTTP client).

## Decision

- **An action that reports declares it.** It implements `ApiAction.Reporting<Outcome, P>`, and its contract declares what it reports: `reports(codec, type, doc)`, one JSON value per report. The registry refuses at start an action that is one without the other, and a route under `/tasks`.
- **The implementation reports through its context.** `context.progress(action)` gives a `ProgressSink<P>` (in `framework-commons`): `report(value)`, and `wanted()`, which turns `false` once the caller no longer wants the answer. Stopping is the implementation's choice: it checks and throws, which undoes a write's transaction. With nobody listening the sink drops every report.
- **The caller hands its sink to the runner.** `ActionRunner.run(action, progress)` runs the action and hands its reports to `progress`. A presenter passes its delivery's `Progress`, which is a `ProgressSink`, so the action's reports reach it with the guards and the merging of its own; `progress.from(map)` turns the action's values into what the screen shows. `run(action)` runs it as any action, and a runner that cannot follow the reports runs it that way.
- **In the process, the reports come as given.** `LocalActionRunner` hands the implementation the caller's sink (through the codec of a report, with `throughCodecs`).
- **Over REST, a task.** A request that prefers it (`Prefer: respond-async`, RFC 7240) is answered at once, `202`, with `Location: <api>/tasks/<id>` and `{"task": "<id>", "progress": null}`. `GET /tasks/<id>` answers `202` with the last report while the action runs, then the action's own answer, as the request would have had it without the preference, kept for two minutes. `DELETE /tasks/<id>` tells the implementation it is no longer wanted. Without the preference the action answers when it is done, as today. `HttpActionRunner.run(action, progress)` asks for the task, looks at it every 250 ms (`pollingEvery`), hands each new report to the sink, and once the sink no longer wants the answer, sends the `DELETE` and throws a `CancellationException`. (ADR 0144: the first look at 50 ms, the `Location` followed, a refused look asked again, the `DELETE` on any exit without the answer, no task for a sink nobody listens to.)
- **A task is its owner's and this instance's.** Its owner is the one of a write's kept answer: the user and the client's id, or the client's id alone. A request with neither is answered when the action is done. Another owner gets `404`, a token that no longer holds `401`, so the client renews it and asks again. An owner runs at most four tasks at a time; one more gets `429` (ADR 0144: four per user, counted until their answers are read, 10,000 in all, and a public action's task its client's). The tasks are in the memory of the instance that runs them, as the kept answers are: an API client stays on one instance, routed by its `Authorization` header. They run on the server's scheduler (ADR 0110): `new ApiDispatcher(registry, new ApiTasks(scheduler))`, and `ApiTasks.close()` on the clean-up. A dispatcher made without tasks answers every action when it is done.
- **The OpenAPI document says so.** An action that reports gets the `Prefer` header and a `202` with its task's schema (`<Action>Task`), and the document gets `/tasks/{task}` (`TaskFollow`, `TaskStop`).

## Consequences

- An action keeps its rules and its transaction however long it runs, and the screen shows how far it got, in every shell: in the process the reports come as the implementation gives them, over REST every quarter of a second.
- Over REST a report is seen only when the runner looks: reports between two looks are merged, and those made just before the action is done come as its answer. The screen shows the newest report anyway, as a delivery merges what comes faster than its turns.
- A task does not survive its instance. A client whose task is gone gets `404`, as for a kept answer.
- The Store's image change reports its steps (`ProductImageUpdate.Step`: `CHECKING`, `SAVING`), and the product screen shows them after its own "Reading the image".

## Alternatives considered

- **Nothing over REST.** The reports would reach only the presenters on the server, and an HTTP client or teavm.web would see one silent step. The task costs one class on the server and a loop in the runner.
- **The tasks in the database.** Any instance could answer a look at a task, but each report would be a write. The tasks follow the kept answers, which are in memory for the same reason.
- **Always a task for an action that reports.** One behavior, but a client such as `curl` would need two calls for every such action, and the preference is what HTTP has for this.
- **A sink typed by nothing.** `run(action, progress)` on any action, with `context.progress()` giving a sink of `Object`, would save `ApiAction.Reporting`, but a report of one type read as another would fail only when it came, in a turn of the presenter.
