# 0147. A task past its time counts for no one

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0144](0144-a-task-is-its-users-and-a-runner-follows-it-where-it-is-told.md)

## Context

A task's answer is kept for two minutes (`ApiTasks.KEPT`), and a sweep drops those past that time every minute. Between the two, a task past its time was still counted: a user whose four tasks were done and never read was refused with `429` until the sweep came, though none of the four could be read any more. With the instance full (`MAX_TASKS`), one more task was refused even when tasks read or past their time could have made room.

## Decision

- **A task past its time counts for no one**, whether the sweep has dropped it yet or not: it is out of its user's four, and asked for, it is `404`, as a task no longer kept is.
- **A full instance makes room first**: the tasks read or past their time are dropped, and one more task is refused, `429`, only when every task left is running or done with an answer not yet read and still kept.

## Consequences

- What a user may start depends only on what it still holds, not on when the sweep last ran.
- No answer a client may still read is ever dropped to make room.
