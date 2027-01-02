# Architecture decision records

Each record states one decision that shapes this reference architecture: the problem it answered, what was decided, and what follows from it, including what it costs. They are written for engineers who adopt the architecture, or who wonder why the code is the way it is before changing it. The architecture documents in [docs/](../) describe how the code works; these records say why.

A record is not edited once accepted, except to fix a mistake or a link. A decision that changes gets a new record, and the old one's status says which record supersedes it.

| # | Decision | Status |
|---|---|---|
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions | Accepted |
| [0002](0002-the-cube-knows-only-scopes.md) | The Cube knows only scopes; each rendering technology owns and releases its views | Accepted |
| [0003](0003-places-declared-by-keys-classes.md) | Places are declared by keys classes, in a tree | Accepted |
| [0004](0004-actions-are-guarded-scope-fields.md) | Actions are guarded fields of the scope | Accepted; amended by 0021, 0043, 0045, 0080 |
| [0005](0005-computed-state-once-per-paint.md) | Computed state is committed once per paint cycle | Superseded by 0022 |
| [0006](0006-access-control-at-the-rest-boundary.md) | Access control lives at the REST boundary, as a data policy per entity | Superseded by 0041 |
| [0007](0007-resource-calls-named-by-http-verbs.md) | Resource calls are named by HTTP-like verbs; writes open the transaction | Accepted; amended by 0041 |
| [0008](0008-read-only-and-read-write-repositories.md) | Read-only and read-write repository contracts | Accepted |
| [0009](0009-programmatic-transactions-per-module.md) | Programmatic CMT-style transactions, dual JTA/JDBC, one TransactionService per module | Accepted |
| [0010](0010-client-driven-remote-transactions.md) | Client-driven remote transactions over REST | Superseded by 0041 |
| [0011](0011-persistence-with-jooq.md) | Persistence with jOOQ's type-safe DSL, no SQL strings | Accepted |
| [0012](0012-criteria-are-fields-of-criterion.md) | Criteria are fields of `Criterion`; requests accumulate with AND; alternative groups are server-side only; an empty `in` matches no row | Accepted |
| [0013](0013-dependency-injection-without-a-framework.md) | Dependency injection without a framework: `BEAN` holders filled by composition roots | Accepted |
| [0014](0014-server-driven-remote-views.md) | Server-driven remote views over the bridge/skeleton protocol | Accepted; amended by 0023, 0040, 0080 |
| [0015](0015-the-server-prices-items.md) | The server decides the price of an item | Superseded by 0020 |
| [0016](0016-framework-published-apart-from-the-demo.md) | The framework is published apart from the demo | Accepted |
| [0017](0017-fluent-entities-public-structs.md) | Entities have a fluent API; presentation structs keep public fields | Accepted; amended by 0174 |
| [0018](0018-five-view-technologies-share-the-presenters.md) | Five view technologies share the same presenters and scopes | Accepted |
| [0019](0019-api-response-headers.md) | Security headers, cache and Server-Timing on every API response | Accepted |
| [0020](0020-the-price-of-an-item-is-its-products.md) | The price of an item is always its product's, for every role | Accepted |
| [0021](0021-actions-run-one-at-a-time.md) | The actions of one application run one at a time | Accepted; amended by 0039 |
| [0022](0022-computed-state-in-every-host.md) | Computed state is committed once per paint cycle, in every host | Accepted |
| [0023](0023-remote-channel-key-per-connection.md) | The remote channel: a key agreed per connection, HMAC signatures, a versioned protocol | Accepted; amended by 0040, 0058, 0082 |
| [0024](0024-scram-sign-in.md) | Sign-in with SCRAM-SHA-256; failed sign-ins slow the account down | Accepted; amended by 0046 |
| [0025](0025-explicit-work-directory.md) | Every host runs from an explicit work directory | Accepted |
| [0026](0026-metrics-and-health.md) | Metrics with Micrometer in Prometheus format, behind a token; live and ready health checks | Accepted |
| [0027](0027-design-tokens.md) | One set of design tokens, generated for every view technology | Accepted |
| [0028](0028-ui-texts-in-one-catalog.md) | The UI texts in one catalog per language, translated by the views from keys | Accepted; amended by 0042 |
| [0029](0029-sessions-in-the-database-and-a-mesh-between-instances.md) | Sessions in the database, held in memory once read; the instances tell each other over a WebSocket mesh | Accepted; amended by 0059 |
| [0030](0030-compose-setup-with-two-instances.md) | A compose setup with two instances, its image made from what Maven built | Accepted |
| [0031](0031-remote-transaction-owned-by-user-and-client.md) | A remote transaction belongs to the user's client context, not to the user alone | Superseded by 0041 |
| [0032](0032-a-call-is-carried-out-once.md) | A call is carried out once: the client names its transactions and its writes | Accepted; amended by 0041, 0052, 0060, 0061 |
| [0033](0033-one-remote-transaction-per-user-at-a-time.md) | One remote transaction per user at a time: the other begins wait their turn | Superseded by 0041 |
| [0034](0034-a-login-is-unique-whatever-its-case.md) | A login is unique whatever its case | Accepted |
| [0035](0035-a-remote-view-follows-its-user.md) | A remote view follows its user | Accepted; amended by 0041, 0054 |
| [0036](0036-the-row-cap-holds-for-collections.md) | What a projection may ask is the repository's to say | Accepted |
| [0037](0037-a-failed-navigation-is-undone-not-walked-back.md) | A failed navigation is undone, not walked back | Accepted; amended by 0039 |
| [0038](0038-the-cart-buys-at-the-total-it-shows.md) | The cart buys at the total it shows | Accepted; amended by 0055 |
| [0039](0039-what-a-failed-navigation-cannot-undo-waits-for-its-commit.md) | What a failed navigation cannot undo waits for its commit | Accepted; amended by 0168 |
| [0040](0040-a-scope-goes-as-a-patch-of-what-changed.md) | A scope goes as a patch of what changed | Accepted; amends 0023; amended by 0056, 0058 |
| [0041](0041-presenters-reach-the-server-through-actions.md) | Presenters reach the server through actions | Accepted; supersedes 0006, 0010, 0031, 0033; amends 0007, 0032, 0035; partly superseded by 0060 |
| [0042](0042-message-arguments-are-typed.md) | Message arguments are typed, and the view formats them | Accepted; amends 0028; amended by 0100 |
| [0043](0043-the-scope-declares-its-remote-contract.md) | The scope declares its remote contract, and the clients' side is generated | Accepted; amends 0004; its annotation superseded by 0045 |
| [0044](0044-a-load-runs-off-the-turn-of-the-actions.md) | A load runs off the turn of the actions, and its answer comes in a turn of its own | Accepted; amended by 0053, 0104, 0168 |
| [0045](0045-a-remote-event-is-a-final-field-of-the-scope.md) | A remote event is a final field of the scope, and the presenter binds it | Accepted; supersedes the annotation of 0043; amends 0004; amended by 0080, 0169 |
| [0046](0046-the-client-side-holds-no-server-code.md) | The client side holds no server code, and the build says so | Accepted; amends 0024 |
| [0047](0047-the-error-a-scope-shows-is-one-prop.md) | The error a scope shows is one prop: its code and its message together | Accepted |
| [0048](0048-an-action-holds-its-own-structures.md) | An action holds its own structures; a subject's shared ones are in its `Structs` | Accepted |
| [0049](0049-an-action-answers-its-outcome.md) | An action answers its `Outcome`: the body, the timing and what the headers carry | Accepted; partly superseded by 0060 |
| [0050](0050-an-action-for-some-roles-declares-and-checks-them.md) | An action for some roles declares them and checks them in its implementation | Accepted |
| [0051](0051-the-generated-contract-sends-the-events-and-types-the-state.md) | The generated view contract sends each event and types each scope's state | Accepted; amended by 0171 |
| [0052](0052-a-purchase-is-made-once-per-checkout.md) | A purchase is made once per checkout | Accepted; amends 0032 |
| [0053](0053-a-load-the-screen-does-not-need-is-complementary.md) | A load the screen does not need is complementary | Accepted; amends 0044 |
| [0054](0054-the-persistent-sign-in-is-a-server-side-record.md) | The persistent sign-in is a server-side record | Accepted; amends 0035 |
| [0055](0055-a-presenter-asks-and-tells-through-the-applications-dialogs.md) | A presenter asks and tells through the application's dialogs, one at a time | Accepted; amends 0038 |
| [0056](0056-a-value-set-again-equal-is-no-change-and-a-prop-is-drawn-again-alone.md) | A value set again equal is no change, and a prop is drawn again alone | Accepted; amends 0040 |
| [0057](0057-a-navigation-finishes-whole-before-the-next-one-and-its-failures-go-together.md) | A navigation finishes whole before the next one, and its failures go together | Accepted; amends 0037, 0039, 0045 |
| [0058](0058-the-remote-wire-numbers-every-message-and-knows-no-transport.md) | The remote wire numbers every message, and its host knows no transport | Accepted; amends 0023, 0040 |
| [0059](0059-a-session-holds-no-key-pair-and-the-backend-makes-its-jwt-secret.md) | A session holds no key pair, and the backend makes its JWT secret when none is configured | Accepted; amends 0029 |
| [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) | An action declares its contract, and the application holds what runs it | Accepted; supersedes parts of 0041, 0049; amends 0032; amended by 0061 |
| [0061](0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md) | A failure says only what the action declares, and a write that gives credentials keeps no answer | Accepted; amends 0032, 0060 |
| [0062](0062-the-schema-changes-by-recorded-migrations.md) | The schema changes by recorded migrations, each run once | Accepted; amends 0059 |
| [0063](0063-one-name-per-concept.md) | One name per concept, in every client | Accepted |
| [0064](0064-the-application-holds-its-places-root-scope-and-dialogs.md) | The application holds its places, its root scope and its dialogs; a released presenter lets its events go | Accepted (amended by 0075, 0079) |
| [0065](0065-the-api-refuses-what-it-documents-and-keeps-its-secret-in-a-file-of-its-own.md) | The API refuses what it documents, and the backend keeps its secret in a file of its own | Accepted (the image action: superseded by 0072) |
| [0066](0066-a-remote-message-runs-whole-and-a-session-without-user-waits-for-its-client.md) | A remote message runs whole, and a session without a user waits for its client | Accepted |
| [0067](0067-a-remote-client-drops-what-the-server-released-and-keeps-one-history-entry-per-step.md) | A remote client drops what the server released, and keeps one history entry per step | Accepted (amended by 0075 and 0102) |
| [0068](0068-a-null-in-a-structure-is-left-out-and-the-sign-in-waits-for-the-home.md) | A null in a structure is left out, and the sign-in waits for the Home | Accepted |
| [0069](0069-what-the-platform-shapes-and-what-is-kept-on-purpose.md) | What the platform shapes, and what is kept on purpose | Accepted; amended by 0075, 0084 |
| [0070](0070-the-first-message-on-a-connection-answers-the-hello.md) | The first message on a connection answers the hello | Accepted |
| [0071](0071-the-presenters-computed-state-runs-in-a-turn-of-the-actions.md) | The presenters' computed state runs in a turn of the actions | Accepted (amended by 0074) |
| [0072](0072-the-product-images-come-from-the-image-route-not-an-action.md) | The product images come from the image route, not an action | Accepted |
| [0073](0073-the-client-address-comes-from-a-trusted-proxy.md) | The client's address comes from a trusted proxy | Accepted |
| [0074](0074-a-write-takes-the-turn-when-free-and-never-reads-the-presenters.md) | A write takes the turn when it is free, and never reads the presenters | Accepted |
| [0075](0075-a-released-presenter-runs-and-asks-nothing-and-a-scope-declares-its-rows.md) | A released presenter runs and asks nothing more, and a scope declares its rows and its silent events | Accepted |
| [0076](0076-the-application-says-what-outlives-its-connection-and-the-host-writes-nothing-before-a-session-is-made.md) | The application says what outlives its connection, and the host writes nothing before a session is made | Accepted |
| [0077](0077-a-renewal-stores-what-it-read-and-every-failure-of-the-api-has-its-body.md) | A renewal stores what it read, and every failure of the API has its body | Accepted |
| [0078](0078-the-typescript-bridge-is-the-protocols-package-and-its-react-side-and-stops-once.md) | The TypeScript bridge is the protocol's package and its React side, and it stops once | Accepted; names replaced by 0099 |
| [0079](0079-the-application-keeps-the-sessions-cycle-and-the-seed-writes-where-it-was-sent.md) | The application keeps the session's cycle, and the seed writes where it was sent | Accepted |
| [0080](0080-a-scope-dispatches-its-events-and-only-who-publishes-the-address-writes-it.md) | A scope dispatches its events, and only who publishes the address writes it | Accepted |
| [0081](0081-the-remote-channel-holds-to-what-it-promises.md) | The remote channel holds to what it promises | Accepted |
| [0082](0082-one-secret-signs-everything-and-the-api-refuses-what-it-cannot-keep.md) | One secret signs everything, and the API refuses what it cannot keep | Accepted; amends 0023 |
| [0083](0083-the-store-does-what-it-says-on-the-way-out-and-at-the-edges.md) | The Store does what it says, on the way out and at the edges | Accepted; amended by 0084 |
| [0084](0084-a-presenters-slot-is-required-and-the-core-holds-at-its-edges.md) | A presenter's slot is required, and the core holds at its edges | Accepted; amends 0069, 0083 |
| [0085](0085-a-failed-browser-navigation-is-shown-and-the-channel-counts-what-it-did-not-do.md) | A failed browser navigation is shown, and the channel counts what it did not do | Accepted |
| [0086](0086-the-api-keeps-what-it-is-told-apart.md) | The API keeps apart what it is told apart | Accepted |
| [0087](0087-the-store-refuses-early-and-names-what-it-keeps.md) | The Store refuses early, and names what it keeps | Accepted |
| [0088](0088-a-release-settles-every-delivery-and-the-core-keeps-its-public-api.md) | A release settles every delivery, and the core keeps its public API | Accepted; amends 0084 |
| [0089](0089-the-teavm-storage-keeps-what-was-asked-and-the-channel-writes-in-one-order.md) | The TeaVM storage keeps what was asked, and the channel writes in one order | Accepted; amends 0085 |
| [0090](0090-every-answer-varies-by-origin-and-the-api-says-what-it-sends.md) | Every answer varies by origin, and the API says what it sends | Accepted; amends 0086 |
| [0091](0091-a-refused-delete-leaves-every-row-and-the-store-keeps-one-rule-of-space.md) | A refused delete leaves every row, and the Store keeps one rule of space | Accepted; amends 0069, 0087 |
| [0092](0092-the-presenter-maps-come-from-the-constructor-and-nothing-starts-after-the-release.md) | The presenter maps come from the constructor, and nothing starts after the release | Accepted; amends 0088 |
| [0093](0093-a-storage-change-goes-at-once-and-a-handshake-attaches-only-a-live-session.md) | A storage change goes at once, and a handshake attaches only a live session | Accepted; amends 0089 |
| [0094](0094-a-request-is-read-before-who-asks-and-an-answer-leaves-out-what-it-lacks.md) | A request is read before who asks, and an answer leaves out what it lacks | Accepted; amends 0090 |
| [0095](0095-a-repository-refuses-only-a-delete-that-names-no-row.md) | A repository refuses only a delete that names no row | Accepted; amends 0091 |
| [0096](0096-a-schema-description-ends-without-a-period-and-a-number-is-read-without-the-space-around-it.md) | A schema description ends without a period, and a number is read without the space around it | Accepted; amends 0094 |
| [0097](0097-the-guard-of-a-delete-reads-the-criterias-own-fields.md) | The guard of a delete reads the criteria's own fields | Accepted; amends 0095 |
| [0098](0098-a-child-presenter-takes-care-of-a-segment-with-state-of-its-own.md) | A child presenter takes care of a segment with state of its own | Accepted |
| [0099](0099-the-typescript-bridge-has-a-solid-side-and-its-packages-are-named-for-this-port.md) | The TypeScript bridge has a Solid side, and its packages are named for this port | Accepted |
| [0100](0100-the-generators-and-the-migrations-are-modules-of-the-framework-and-a-message-has-plural-and-select.md) | The generators and the migrations are modules of the framework, and a message has plural and select | Accepted |
| [0101](0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md) | The client tells its language and time zone, and the application has a clock | Accepted |
| [0102](0102-an-address-may-take-the-place-of-the-current-history-entry.md) | An address may take the place of the current history entry | Accepted; amended by 0169 |
| [0103](0103-files-go-over-the-remote-channel.md) | Files go over the remote channel | Accepted |
| [0104](0104-a-load-reports-its-progress-while-it-runs.md) | A load reports its progress while it runs | Accepted; amends 0044 |
| [0105](0105-sign-in-and-sessions-are-modules-of-the-framework.md) | Sign-in and sessions are modules of the framework | Accepted |
| [0106](0106-a-remote-application-installs-its-host.md) | A remote application installs its host | Accepted |
| [0107](0107-presenters-are-tested-on-a-test-host.md) | Presenters are tested on a test host | Accepted |
| [0108](0108-the-intent-names-where-the-navigation-goes.md) | The intent names where the navigation goes | Accepted |
| [0109](0109-entities-and-criteria-have-no-codec.md) | Entities and criteria have no codec | Accepted |
| [0110](0110-the-background-work-gets-its-scheduler.md) | The background work gets its scheduler | Accepted |
| [0111](0111-queries-get-an-ambient-folded-text-counts-aggregates-and-joins.md) | Queries get an ambient, folded text, a count with their slice, aggregates, distinct values and joins on demand | Accepted |
| [0112](0112-a-mapping-reads-a-day-and-a-wall-clock-time-as-they-are.md) | A mapping reads a day and a wall-clock time as they are | Accepted |
| [0113](0113-a-relation-whose-key-is-null-reads-as-no-bean.md) | A relation whose key is NULL reads as no bean, by either path | Accepted |
| [0114](0114-an-address-may-take-the-place-of-the-entries-back-to-where-a-place-began.md) | An address may take the place of the entries back to where a place began | Accepted; amended by 0168 |
| [0115](0115-an-addresss-parameters-come-in-the-order-of-the-path.md) | An address's parameters come in the order of the path | Accepted |
| [0116](0116-a-long-action-reports-how-far-it-got-to-its-caller.md) | A long action reports how far it got to its caller | Accepted |
| [0117](0117-a-catalog-of-any-size-compiles-and-a-large-application-splits-it-into-modules.md) | A catalog of any size compiles, and a large application splits it into module catalogs | Accepted |
| [0118](0118-a-socket-proves-its-session-in-the-handshake-and-the-host-guards-the-upgrade.md) | A socket proves its session in the handshake, and the host guards the upgrade | Accepted |
| [0119](0119-an-action-lists-its-members-from-what-it-is-to-how-it-travels.md) | An action lists its members from what it is to how it travels | Accepted |
| [0120](0120-an-implementations-shared-code-has-one-role-per-class-grouped-by-a-prefix.md) | An implementation's shared code has one role per class, grouped by a prefix | Accepted |
| [0121](0121-a-page-takes-no-event-while-its-connection-is-down.md) | A page takes no event while its connection is down | Accepted |
| [0122](0122-a-web-shells-views-take-their-classes-from-typed-selectors.md) | A web shell's views take their classes from typed selectors | Accepted |
| [0123](0123-a-scopes-enum-keeps-its-constants-in-the-view-contract.md) | A scope's enum keeps its constants in the view contract | Accepted |
| [0124](0124-the-catalogs-languages-are-an-enum.md) | The catalog's languages are an enum | Accepted |
| [0125](0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md) | A list's order is typed terms, from the address to the criteria | Accepted |
| [0126](0126-a-form-field-is-one-declaration-of-the-scope.md) | A form field is one declaration of the scope | Accepted |
| [0127](0127-a-fields-writer-keeps-the-views-state-of-the-field.md) | A field's writer keeps the view's state of the field | Accepted |
| [0128](0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md) | The actions a presentation runs in its process run at its clock | Accepted |
| [0129](0129-the-folding-of-text-is-one-rule-for-the-database-the-actions-and-the-presentations.md) | The folding of text is one rule for the database, the actions and the presentations | Accepted |
| [0130](0130-a-lists-page-is-counted-from-one-in-the-address-and-the-presenter.md) | A list's page is counted from one, in the address and in the presenter | Accepted |
| [0131](0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md) | A day, a moment and a time are ISO text, typed in every client | Accepted |
| [0132](0132-a-fields-mark-goes-beside-it-and-a-forms-checks-run-as-one.md) | A field's mark goes beside it, and a form's checks run as one | Accepted |
| [0133](0133-an-update-sets-the-columns-whose-fields-changed.md) | An update sets the columns whose fields changed, in a list with no condition per column | Accepted |
| [0134](0134-a-records-codec-is-generated-from-its-components.md) | A record's codec is generated from its components, at compile time | Accepted |
| [0135](0135-a-projection-reads-its-values-by-a-short-name.md) | A projection reads its values by a short name | Accepted |
| [0136](0136-every-field-of-a-criteria-is-set-by-its-with.md) | Every field of a criteria is set by its `withXxx` | Accepted |
| [0137](0137-an-implementation-is-made-for-each-call.md) | An implementation is made for each call | Accepted |
| [0138](0138-a-session-the-server-lost-is-seen-by-the-runner-of-the-actions.md) | A session the server lost is seen by the runner of the actions | Accepted |
| [0139](0139-every-implementation-is-made-for-each-call.md) | Every implementation is made for each call | Accepted |
| [0140](0140-the-background-work-runs-on-a-few-threads-and-a-cancel-does-not-interrupt.md) | The background work runs on a few threads, and a cancel does not interrupt | Accepted |
| [0141](0141-a-form-value-that-is-no-day-is-the-clients-mistake.md) | A form value that is no day is the client's mistake | Accepted |
| [0142](0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md) | A value is written as the database keeps it, and read back as it was | Accepted |
| [0143](0143-a-views-form-is-taken-whole-and-a-page-down-keeps-nothing-of-before.md) | A view's form is taken whole, and a page that went down keeps nothing of before | Accepted |
| [0144](0144-a-task-is-its-users-and-a-runner-follows-it-where-it-is-told.md) | A task is its user's, and a runner follows it where it is told | Accepted |
| [0145](0145-a-moment-is-cut-at-what-its-column-keeps.md) | A moment is cut at what its column keeps | Accepted |
| [0146](0146-a-hosting-hands-itself-to-the-applications-it-makes.md) | A hosting hands itself to the applications it makes | Accepted |
| [0147](0147-a-task-past-its-time-counts-for-no-one.md) | A task past its time counts for no one | Accepted |
| [0148](0148-only-a-value-written-is-cut-at-its-columns-digits.md) | Only a value written is cut at its column's digits | Accepted |
| [0149](0149-an-insert-writes-the-fields-it-carries.md) | An insert writes the fields it carries | Accepted |
| [0150](0150-an-inserts-conversion-gets-the-null-too.md) | An insert's conversion gets the null too | Accepted |
| [0151](0151-a-related-key-and-a-code-in-one-line.md) | A related key and a code in one line | Accepted |
| [0152](0152-a-write-that-keeps-its-own-transactions-is-said-at-its-registration.md) | A write that keeps its own transactions is said at its registration | Accepted |
| [0153](0153-what-a-bridge-takes-and-sends-around-a-drop.md) | What a bridge takes and sends around a drop | Accepted |
| [0154](0154-the-backend-turns-nothing-open-by-default.md) | The backend turns nothing open by default | Accepted |
| [0155](0155-a-session-is-made-without-its-first-navigation-and-a-message-that-does-not-go-gives-back-what-it-took.md) | A session is made without its first navigation, and a message that does not go gives back what it took | Accepted |
| [0156](0156-a-scope-carries-only-props-and-its-declarations-are-checked-once.md) | A scope carries only props, and its declarations are checked once | Accepted |
| [0157](0157-bytes-bound-as-bytes-a-moment-as-its-column-declares-and-only-the-tested-databases.md) | Bytes bound as bytes, a moment as its column declares, and only the tested databases | Accepted |
| [0158](0158-the-store-decides-in-the-constructor-and-shows-the-clients-day.md) | The Store decides who may in the constructor, shows the client's day, and writes one price | Accepted |
| [0159](0159-a-sign-in-that-comes-after-the-release-keeps-nothing.md) | A sign-in that comes after the release keeps nothing, and ends its persistent sign-in | Accepted |
| [0160](0160-the-jwt-secret-rule-is-the-sign-ins.md) | The JWT secret's rule is the sign-in's, in the framework | Accepted |
| [0161](0161-the-work-directory-is-the-frameworks.md) | The work directory is the framework's | Accepted |
| [0162](0162-a-prop-is-declared-with-its-name.md) | A prop is declared with its name | Accepted |
| [0163](0163-who-may-is-decided-before-the-transaction.md) | Who may is decided before the transaction | Accepted |
| [0164](0164-every-implementation-is-made-without-the-database-in-a-test.md) | Every implementation is made without the database, in one test | Accepted |
| [0165](0165-the-configuration-is-versioned-and-the-secrets-are-local.md) | The configuration is versioned, and the secrets are local | Accepted |
| [0166](0166-cors-is-the-frameworks-and-an-origin-is-compared-by-its-parts.md) | CORS is the framework's, and an origin is compared by its parts | Accepted |
| [0167](0167-what-a-presenter-keeps-for-itself-is-its-own-state.md) | What a presenter keeps for itself is its own state, not its scope's | Accepted |
| [0168](0168-a-failed-navigation-leaves-a-load-on-its-way.md) | A failed navigation leaves a load on its way, and the probe's trial leaves nothing | Accepted; amends 0039, 0044, 0114; amended by 0169, 0170 |
| [0169](0169-an-action-inside-a-navigation-publishes-no-address.md) | An action inside a navigation publishes no address | Accepted; amends 0045, 0102, 0168 |
| [0170](0170-the-way-back-of-a-failed-navigation-gives-up-no-load.md) | The way back of a failed navigation gives up no load | Accepted; amends 0168 |
| [0171](0171-the-contract-gives-each-scopes-id-apart-from-its-emitter.md) | The TypeScript contract gives each scope's id apart from its emitter | Accepted; amends 0051 |
| [0172](0172-a-deployed-file-is-served-whatever-its-extension.md) | A deployed file is served whatever its extension, unless it is hidden | Accepted |
| [0173](0173-a-forms-checks-run-even-when-a-fields-reaction-fails.md) | A form's checks run even when a field's reaction fails | Accepted; adds to 0132 |
| [0174](0174-an-entity-declares-no-interface.md) | An entity declares no interface | Accepted; amends 0017 |
| [0175](0175-a-list-of-related-entities-is-compared-by-its-keys.md) | A list of related entities is compared by its keys | Accepted; adds to 0151 |

New record: copy the shape of an existing one (`# NNNN. <decision as a sentence>`, Date, Status, Context, Decision, Consequences, and Alternatives considered when there were real ones), take the next number, and add it to this table.
