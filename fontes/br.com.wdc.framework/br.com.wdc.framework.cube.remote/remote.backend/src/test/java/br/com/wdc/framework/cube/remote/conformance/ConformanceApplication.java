package br.com.wdc.framework.cube.remote.conformance;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ClientFileException;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubeKeys;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.Delivery;
import br.com.wdc.framework.cube.Download;
import br.com.wdc.framework.cube.EmptyScope;
import br.com.wdc.framework.cube.DownloadProp;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.FieldProp;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.PresenterBase;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopesProp;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplication;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteApplicationSupport;
import br.com.wdc.framework.cube.remote.RemoteHosting;

/**
 * The conformance application of {@code conformance/README.md}: a counter, and rows that can be added and removed. Its
 * root scope (vid {@code c0ffee000001}) has a {@code count} and a list of {@code rows}; event {@code 1} adds one to the
 * count, event {@code 2} adds a row whose {@code label} is the form value {@code p.label}. A row (vid
 * {@code c0ffee000002}) has a {@code label}, and event {@code 1} removes it. Event {@code 3} shows the client's language
 * and time zone in {@code locale}; events {@code 4} and {@code 5} go to the tab {@code p.tab} ({@code ct-tab} in the
 * address), the second in the place of the history's current entry; the tab {@code moved} goes on to {@code there}.
 * Event {@code 9} goes to the tab {@code p.tab} in the place of the entries under the place {@code record}, whose child
 * is {@code dialog}; the place {@code other} is beside {@code record}. No event goes to those three. Its form field
 * {@code note} goes with the next event, and event {@code 11} copies it into {@code saved}; its form field
 * {@code amount} goes at once, as event {@code 10}, kept at most 100, and {@code doubled} is twice it.
 */
public final class ConformanceApplication extends CubeApplication implements RemoteApplication {

    public static final class CounterScope extends Scope {

        public static final String CLASS_ID = "c0ffee000001";

        public final Prop<Integer> count = prop(0);
        public final ScopesProp<RowScope> rows = scopes();
        public final Prop<String> locale = prop();
        public final Prop<String> tab = prop();
        public final Prop<String> files = prop();
        public final DownloadProp download = downloadProp();

        public final Event onIncrement = event(1);
        public final EventOf<String> onAddRow = eventOf(2, FormParam.asString("p.label"));
        public final Event onShowLocale = event(3);
        public final EventOf<String> onOpenTab = eventOf(4, FormParam.asString("p.tab"));
        public final EventOf<String> onReplaceTab = eventOf(5, FormParam.asString("p.tab"));
        public final EventOf<List<ChosenFile>> onReadFiles = eventOf(6, FormParam.files("p.files"));
        public final EventOf<ChosenFile> onReadHead = eventOf(7, FormParam.file("p.file"));
        public final Event onOfferDownload = event(8);
        public final EventOf<String> onReplaceUpToRecord = eventOf(9, FormParam.asString("p.tab"));

        public final FieldProp<String> note = field(FormParam.asString("note"), null);
        public final Prop<String> saved = prop();
        public final Event onSaveNote = event(11);

        public final FieldProp<Integer> amount = liveField(10, FormParam.asInt("amount"), null);
        public final Prop<Integer> doubled = prop();
    }

    /** The counter's place and its one name, the tab it shows ({@code ct-tab}). */
    static final class CounterKeys extends CubeKeys<ConformanceApplication> {

        CounterKeys(ConformanceApplication app) {
            super(app, null, PLACE);
        }

        CounterKeys(ConformanceApplication app, CubeIntent intent) {
            super(app, intent, PLACE);
        }

        String tab() {
            return intent().getParameterAsString("ct-tab", null);
        }

        CounterKeys withTab(String tab) {
            intent().setParameter("ct-tab", tab);
            return this;
        }
    }

    public static final class RowScope extends Scope {

        public static final String CLASS_ID = "c0ffee000002";

        public final Prop<String> label = prop();

        public final Event onRemove = event(1);
    }

    static final class CounterPresenter extends AbstractCubePresenter<ConformanceApplication, CounterScope> {

        CounterPresenter(ConformanceApplication app) {
            super(app, new CounterScope());
            this.scope.onIncrement.bind(this::onIncrement);
            this.scope.onAddRow.bind(this::onAddRow);
            this.scope.onShowLocale.bind(this::onShowLocale);
            this.scope.onOpenTab.bind(this::onOpenTab);
            this.scope.onReplaceTab.bind(this::onReplaceTab);
            this.scope.onReadFiles.bind(this::onReadFiles);
            this.scope.onReadHead.bind(this::onReadHead);
            this.scope.onOfferDownload.bind(this::onOfferDownload);
            this.scope.onReplaceUpToRecord.bind(this::onReplaceUpToRecord);
            this.scope.onSaveNote.bind(this::onSaveNote);
            this.scope.amount.onInput(this::onAmount);
        }

        private void onSaveNote() {
            this.scope.saved.set(this.scope.note.get());
        }

        private void onAmount(Integer amount) {
            var kept = amount == null ? null : Math.min(amount, 100);
            this.scope.amount.set(kept);
            this.scope.doubled.set(kept == null ? null : kept * 2);
        }

        /** The files read, as {@code files} shows them. */
        private final Delivery<String> reads = delivery(this::onFilesRead);

        /** What a navigation does to the counter before it is accepted: nothing, unless a test needs it slow or failing. */
        static volatile java.util.function.Consumer<CounterScope> duringApply = scope -> {
            // NOOP
        };

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            if (!initialization) {
                duringApply.accept(this.scope);
            }
            var keys = new CounterKeys(this.app, intent);
            if ("moved".equals(keys.tab())) {
                // a tab that moved: the navigation goes on to where it is now
                keys.withTab("there")
                        .flip();
                return false;
            }
            this.scope.tab.set(keys.tab());
            return super.applyParameters(intent, initialization, deepest);
        }

        @Override
        public void publishParameters(CubeIntent intent) {
            var tab = this.scope.tab.get();
            if (tab != null) {
                new CounterKeys(this.app, intent).withTab(tab);
            }
        }

        // :: Events

        private void onIncrement() {
            this.scope.count.set(this.scope.count.get() + 1);
        }

        private void onOpenTab(String tab) {
            new CounterKeys(this.app)
                    .withTab(tab)
                    .flip();
        }

        private void onReplaceTab(String tab) {
            new CounterKeys(this.app)
                    .withTab(tab)
                    .flipReplacing();
        }

        private void onReplaceUpToRecord(String tab) {
            new CounterKeys(this.app)
                    .withTab(tab)
                    .flipReplacing(RECORD);
        }

        private void onReadFiles(List<ChosenFile> chosen) {
            var calls = new ArrayList<Map.Entry<ChosenFile, ThrowingSupplier<byte[]>>>();
            for (var file : chosen) {
                calls.add(Map.entry(file, this.app.clientFile(file, 8)));
            }
            this.reads.start(() -> {
                var shown = new ArrayList<String>();
                for (var call : calls) {
                    shown.add(shown(call.getKey(), call.getValue(), "="));
                }
                return String.join(",", shown);
            });
        }

        private void onReadHead(ChosenFile file) {
            var call = this.app.clientFileHead(file, 2);
            this.reads.start(() -> shown(file, call, "^"));
        }

        /** {@code <name><mark><content>}, or {@code <name>:<reason>} when the file could not be read. */
        private static String shown(ChosenFile file, ThrowingSupplier<byte[]> call, String mark) throws Exception {
            try {
                return file.name() + mark + new String(call.getThrows(), StandardCharsets.UTF_8);
            } catch (ClientFileException e) {
                return file.name() + ":" + e.reason();
            }
        }

        private void onFilesRead(String shown) {
            this.scope.files.set(shown);
        }

        private void onOfferDownload() {
            this.scope.download.set(Download.of("hello.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)));
        }

        private void onShowLocale() {
            var told = this.app.clientLocale();
            this.scope.locale.set(told.language() + " " + told.timeZone());
        }

        private void onAddRow(String label) {
            var row = new RowScope();
            row.label.set(label);
            row.onRemove.bind(new RowEvents(row)::onRemove);
            var rows = new ArrayList<>(this.scope.rows.get());
            rows.add(row);
            this.scope.rows.set(rows);
        }

        /** The events of one row, which need the row. */
        private final class RowEvents {

            private final RowScope row;

            RowEvents(RowScope row) {
                this.row = row;
            }

            void onRemove() {
                var rows = new ArrayList<>(CounterPresenter.this.scope.rows.get());
                rows.remove(this.row);
                CounterPresenter.this.scope.rows.set(rows);
            }
        }
    }

    /** A place no event goes to: it is only there to be under, or beside, the place a history replace names. */
    static final class LeafPresenter extends AbstractCubePresenter<ConformanceApplication, EmptyScope> {

        LeafPresenter(ConformanceApplication app) {
            super(app, new EmptyScope());
        }
    }

    static final CubePlace PLACE = CubePlace.root("counter", CounterPresenter::new);
    static final CubePlace RECORD = PLACE.child("record", LeafPresenter::new);
    static final CubePlace DIALOG = RECORD.child("dialog", LeafPresenter::new);
    static final CubePlace OTHER = PLACE.child("other", LeafPresenter::new);

    private final RemoteHosting<ConformanceApplication> hosting;
    private final RemoteApplicationSupport support;

    private ConformanceApplication(String id, RemoteHosting<ConformanceApplication> hosting) {
        super(List.of(PLACE, RECORD, DIALOG, OTHER));
        this.hosting = hosting;
        this.support = hosting.attach(this, id);
        this.useHost(this.support.clientHost());
    }

    /** The registry's factory: the session made from its first message, as the protocol says. */
    public static RemoteApplicationRegistry<ConformanceApplication> registry(RemoteAppSecurity security) {
        var holder = new Object() {
            RemoteHosting<ConformanceApplication> hosting;
        };
        holder.hosting = new RemoteHosting<>(security, id -> new ConformanceApplication(id, holder.hosting));
        return holder.hosting.registry();
    }

    /** Runs each time the presenters' computed state is committed, before it: for the tests. */
    volatile Runnable onCommitComputedState = () -> {
    };

    @Override
    public void commitComputedState() {
        this.onCommitComputedState.run();
        super.commitComputedState();
    }

    /** Runs each time the presenters publish the address, before they do: for the tests. */
    volatile Runnable onPublishParameters = () -> {
    };

    @Override
    public void publishParameters(CubeIntent intent) {
        this.onPublishParameters.run();
        super.publishParameters(intent);
    }

    @Override
    public RemoteApplicationSupport getRemote() {
        return this.support;
    }

    @Override
    public PresenterBase getRootPresenter() {
        return this.presenterMap.get(PLACE.getId());
    }

    @Override
    public boolean keepsSessionWithoutConnection() {
        return false;
    }

    @Override
    public void release() {
        this.hosting.release(this, super::release);
    }
}
