# Glossary

Every concept of the framework has one name ([ADR 0063](../../../docs/adr/0063-one-name-per-concept.md)), and this page says what each one means. The names are grouped by layer. Inside a group, a term comes after the terms it uses. *Italic* marks a term defined elsewhere on this page.

## The screen

| Term | What it is | In the code |
|---|---|---|
| **Scope** | The state of one piece of screen, as the view reads it: observed fields and the events the view may fire. A presenter publishes one; the view draws it. | `Scope`, `XxxScope` |
| **Prop** | An observed field of a *scope*. Setting a different value asks for a redraw by itself. | `Prop`, `prop(...)` |
| **Kept prop** | A *prop* that a failed *navigation* does not take back, such as a notice. | `keptProp(...)` |
| **Own state** | A *prop* the presenter keeps for itself and no *view* reads: a failed *navigation* takes it back, and it goes to no client. | `state(...)` in the presenter |
| **Error prop** | The one error a screen shows: a code and a *message*, or nothing. | `ErrorProp`, `errorProp()` |
| **Rows** | A list of smaller *scopes*, one per item, each drawn by a view of its own. | `ScopesProp`, `scopes()` |
| **Event** | Something the view fires, declared as a final field of the *scope*, with a code and the form values it reads. The presenter binds it once. | `Event`, `EventOf`, `FormParam` |
| **Class id** | The name a remote client gives the view of a *scope*. | `static final String CLASS_ID` |
| **Segment** | A smaller *scope* inside its owner's scope, with no presenter: the owner fills it and binds its *events*. | an inner `Scope` class |
| **View** | Whatever a rendering technology draws a *scope* with. The framework has no view type: each technology keeps its own catalog and releases the views nobody asks for. | `viewOf(scope)` in each technology |
| **Field** | What the user types in a form, declared as one field of the *scope*. It goes with the page's next *event*, or at once as a silent event (a live field); the presenter binds a reaction only where it has one. | `FieldProp`, `field(...)`, `liveField(...)`, `onInput(...)` |
| **Marked field** | A *field* that shows what is wrong with it: its mark goes beside it as `<field>Error`. A form's checks run together over the scope. | `MarkedField`, `markedField(...)`, `FormChecks` |
| **Emitter** and **state** | The generated client side of a *scope*: the state types what the view reads, and the emitter sends its *events*. | `XxxEmitter`, `XxxState` |

## The presenter

| Term | What it is | In the code |
|---|---|---|
| **Application** | The root of one user's presentation: its *places*, its presenters, its *dialogs*, its *runner* and its host. | `CubeApplication`, `XxxApplication` |
| **Presenter** | The code behind one *scope*: it fills the scope, binds its *events* and calls *actions*. It never sees a *view*. | `AbstractCubePresenter<A, S>` |
| **Child presenter** | A presenter that an owner presenter makes for a piece with state of its own (a tab, a picker) that is not a *place*. | `ChildPresenter` |
| **Turn of the actions** | The application runs its *events*, *deliveries* and *navigations* one at a time. Every change to the presentation happens in a turn. | `runAction` |
| **Delivery** | A load that runs off the *turn*: the call runs on another thread, and its answer comes back in a turn of its own, guarded. | `Delivery`, `delivery(done, failed)` |
| **Complementary** | A *delivery* that only completes the screen. The *navigation* does not wait for it. | `.complementary()` |
| **Progress** | What a long call reports while it runs. Each report reaches the presenter in a turn of its own, and the newest wins. | `.reporting(handler)`, `Delivery.Progress`, `ProgressSink` |
| **Answer** | A value one action waits for and another gives, such as the user's reply to a question. Waiting does not block the *turn*. | `Answer`, `app.await(answer)` |
| **Dialog** | A question or a notice the user answers or closes, one at a time. The application shows it in a *prop* of its root scope. | `Dialogs`, `confirm`, `alert` |

## Navigation

| Term | What it is | In the code |
|---|---|---|
| **Place** | A destination of the application, in a tree. Each place makes its presenter. | `CubePlace` |
| **Keys** | The class that declares a *place* and is the only one that knows the place's parameter names (a two-letter prefix). | `XxxKeys extends CubeKeys` |
| **Intent** | A *navigation*'s target: the *place* and its parameters. Its text form is the address. | `CubeIntent` |
| **Address** | The deepest *place*'s name plus the query string, as the browser shows it: `product?pr-id=42`. | `intent.toString()`, `app.flip(String)` |
| **Navigation** | Taking the *application* to an *intent*. Each presenter on the path gets the intent, and the presenters off the path are released. | `keys.flip()`, `CubeNavigation` |
| **Guard** | A presenter on the path that sends the *navigation* elsewhere, such as to the sign-in. | a redirect in `applyParameters` |
| **Slot** | The point where a parent shows its child's *scope*. The parent offers it in the *intent*, and the child hands its scope to it. | `ScopeSlot`, `CubeIntent.setScopeSlot`/`showScope` (the Store's keys wrap them as `withParentSlot`/`showInParent`) |
| **Journal** | The record of every *prop* a *navigation* changed. If the navigation fails, the journal puts the props back exactly. | `PropJournal` |
| **After the commit** | Work that a *navigation* starts outside its *props* (a timer, a subscription). It runs only if the navigation is accepted. | `app.afterCommit(...)` |
| **Sort terms** | A list's order by its fields, each ascending or descending, in the address, an event and an action's parameter alike: `petCount:desc,name`. | `SortTerm`, `setSortParameter`, `sortList(...)` |
| **Page** | A list's page, counted from 1; the first is left out of the address. | `setPageParameter`, `getParameterAsPage`, `PageCount` |
| **History entry** | One step of the browser's Back. An address may take the current entry's place, or the place of the entries back to where a *place* began. | `flipReplacing()`, `replaceHistoryEntry()`, `flipReplacing(place)` |

## The server

| Term | What it is | In the code |
|---|---|---|
| **Action** | One thing a screen asks of the server: an immutable class, named by its subject and a verb. | `ApiAction<Outcome>`, `ProductQuery` |
| **Contract** | What an *action* is on the wire: its method, route, parameters, body, answer and errors. The route table, the checks at start and the OpenAPI document all read it. | `ActionContract`, `CONTRACT` |
| **Outcome** | What an *action* answers: the body first, then the timing. | the nested record `Outcome` |
| **Implementation** | The server code of an *action*, made for each call from its *context*. It decides who may take the action for this use. | `ApiCall`, `XxxImpl` |
| **Aux class** | Code several *implementations* of a subject share, one role each: rows, fields read, filters, lookups, a rule. | `AuxProductRows` |
| **Codec** | How a record travels as JSON. It is generated from the record's components at compile time, with no reflection. | `@JsonRecord`, `@JsonField`, `JsonCodec` |
| **Criteria** | What a repository's query receives, a `Criterion` per field, set by its `withXxx`. Criteria stay on the server. | `XxxCriteria`, `Criterion`, `Criteria.with` |
| **Projection** | The fields a read brings, marked on an empty entity. | `ProjectionValues.PV` (`withId(PV.i64)`) |
| **Context** | What an *implementation* knows about the request: the user, the client's address, language, time zone and clock. | `ApiContext` |
| **Runner** | What runs an *action* for an *application*: in the server's process, or over REST. | `ActionRunner`, `LocalActionRunner`, `HttpActionRunner` |
| **Registry** | Every *implementation*, checked at start against the *actions* the application declares. | `ApiRegistry`, `requireExactly` |
| **Task** | An *action* that reports its *progress* over REST. The client follows it at `/tasks/<id>`. | `ApiTasks`, `Prefer: respond-async` |
| **Kept answer** | The answer to a write, kept so that the same write sent again (the same `X-Request-Id`) is carried out once. | `X-Request-Id` |
| **Session** | A signed-in user: the access token, the refresh token, and the cycle that starts, renews and ends them. | `UserSession`, `SessionApplication` |
| **Scheduler** | The executor a server hands to what runs in the background. | `ThreadScheduledExecutor`, `ScheduledExecutor` |
| **Migration** | A recorded change to the schema. Each step runs once. | `Migration`, `MigrationRunner` |

## The hosts

| Term | What it is | In the code |
|---|---|---|
| **Host** | What an *application* asks of its client: storage, the history, files, the work off the *turn*. Each host installs one. | `ClientHost`, `useHost(...)` |
| **Remote host** | The server side of a remote client. It sends each *scope* over a WebSocket and runs the client's *events*. | `RemoteDispatcher`, `RemoteHosting`, `RemoteViewImpl` |
| **Shell** | A remote client: React, Flutter, TeaVM, SWT, Codename One. It draws the *scopes* it gets and sends *events* back. | `remote.shell.*` |
| **Bridge** | The library a *shell* is built on. It speaks the protocol, ciphers values and keeps the views. | `remote.bridge.*` |
| **Local host** | A host where the *presenters* and their *views* share one process, such as Vaadin, SWT or teavm.web. | `view.vaadin`, `view.swt`, `view.teavm` |
| **Chosen file** | A file the user picked, as the client describes it. The presenter reads it, up to a limit it sets, inside a *delivery*. | `ChosenFile`, `app.clientFile(file, limit)` |
| **Download** | A file the presenter offers. It goes out as an address signed for the session. | `Download.of(...)`, `downloadProp()` |
| **Client locale** | The language and time zone the client tells. The *application*'s clock runs in that zone, and so do the *actions* it runs in its process. | `ClientLocale`, `clientLocale()`, `clock()` |
| **Test host** | The host an application under test installs. It holds the calls made off the *turn* until the test runs them, and records the history. | `TestHost`, `TestViews`, `TestDialogs` |

## Generated code

| Term | What it is | In the code |
|---|---|---|
| **Message** | A text key and its arguments. The presenter puts a message in a *scope*, and the view translates it. | `Message`, `Messages.xxx(...)` |
| **Design token** | A named color, spacing, radius or type style, generated for every technology. | `tokens.json` |
| **ISO text** | How a day, a moment and a time travel: one ISO text each, the seconds always written, typed in every client. | `IsoText`, `IsoDate`/`IsoDateTime`/`IsoTime` |
| **Guard test** | A test that fails when a generated file is stale, missing or left over. | `GeneratedFiles.assertFresh()` |
