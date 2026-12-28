# Guides to the WDC Framework

These guides teach how to build an application on the framework. The WDC Store, the sample application in this repository, supplies the examples, but every guide is about your own application. Read them in this order the first time; after that, each one stands on its own.

| # | Guide | What you get from it |
|---|---|---|
| 1 | [Your first screen, end to end](tutorial.md) | The pieces one screen is made of, written in the order you write them: place, scope, presenter, action, texts, view, test |
| 2 | [The presentation layer, feature by feature](presentation-guide.md) | One recipe per thing a screen does: events, navigation and history, guards, composition, loads and progress, dialogs, files, the client's language and clock |
| 3 | [Writing an action](actions-guide.md) | How a screen asks the server for something: the action, its contract, its errors, its implementation, a write sent again, progress over REST |
| 4 | [Securing an application](security-guide.md) | Sign-in and sessions, who may take each action, and a checklist |
| 5 | [Putting an application together](hosting-guide.md) | The server's composition root, the scheduler, the database, the remote host and the local hosts |
| 6 | [Testing an application](testing-guide.md) | What to test at which layer: presenters on the test host, actions in the process and over REST, generated files |
| — | [Glossary](glossary.md) | The name of every concept, and what it means |

## Elsewhere

- **Each module's README** lists its types: see the module table in the [framework README](../README.md#modules).
- **Why the code is the way it is:** the [architecture decision records](../../../docs/adr/README.md). Each record states one decision, the problem it answered and what it costs.
- **The architecture as a whole:** [Cube MVP — Multiplatform Presentation Architecture](../../../docs/cube-mvp-multiplatform-architecture.md), [the data layer](../../../docs/data-layer.md), [the security architecture](../../../docs/security-architecture.md), [the remote protocol](../../../docs/bridge-skeleton-protocol.md) and [running several instances](../../../docs/running-several-instances.md).
