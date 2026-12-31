package br.com.wdc.framework.cube.remote;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.cube.Scope;

/**
 * What the remote host draws a scope with: the client's view of it, known by an instance id.
 * <p>
 * Each scope drawn for a client (a presenter's, a segment's, a row's) gets one, made by the application
 * ({@link RemoteApplicationSupport#viewOf}) the first time a scope that holds it is written: it tracks whether the
 * client needs the scope again, and hands an event and its form data to the scope ({@link Scope#dispatch},
 * {@link Scope#sync}), which runs what the presenter bound with that code.
 * <p>
 * The first writing of a scope carries it whole; each one after it, only the props changed since the one before (a
 * patch). The whole scope goes again when the presenter asks for it ({@link Scope#changed()}) and when the client may
 * have lost what it had ({@link #resend()}).
 * <p>
 * Writing a scope is drawing it, and that is where a scope that left is noticed: each view keeps, field by field, the
 * views it referred to the last time the field was written, and lets go of those it no longer refers to — with the
 * views they referred to in turn. Nothing else releases a view; the presenters do not take part.
 */
public class RemoteViewImpl {

    protected final RemoteApplication app;
    protected final Scope scope;
    protected final String instanceId;

    /** What the scope is told to call on a change: kept to take back only this one. */
    private final Runnable updater = this::update;

    /** The views this one referred to, by the field that held them, the last time the field was written. */
    private final Map<String, Set<RemoteViewImpl>> children = new HashMap<>();

    /**
     * The stamp ({@link Scope#stamp()}) the client has the scope as of: taken before the last writing read the values.
     * Negative while the client has never had it.
     */
    private long sentAt = -1;

    /** The next writing carries the whole scope: the client may have lost what it had. */
    private final AtomicBoolean wholeDue = new AtomicBoolean();

    /** The views whose last writing referred to this one. */
    private final Set<RemoteViewImpl> holders = new HashSet<>();

    private boolean released;

    /** The view of a scope: its events go to what the presenter bound on the scope. */
    public RemoteViewImpl(RemoteApplication app, Scope scope, String classId) {
        this(app, scope, classId, classId + ":" + app.nextInstanceId());
    }

    /** The same, with a given instance id (the browser's, which every client knows). */
    public RemoteViewImpl(RemoteApplication app, Scope scope, String classId, String instanceId) {
        this.app = app;
        this.scope = scope;
        this.instanceId = instanceId;
        this.scope.setUpdater(this.updater);
        this.app.putView(this);
        this.app.markDirty(this);
    }

    /**
     * The remote host's view for any scope: what a client knows it by is the {@code CLASS_ID} the scope class
     * declares (a {@code public static final String}).
     */
    public static RemoteViewImpl forScope(RemoteApplication app, Scope scope) {
        return new RemoteViewImpl(app, scope, classIdOf(scope.getClass()));
    }

    /** Each scope class's {@code CLASS_ID}, read once. */
    private static final ClassValue<String> CLASS_IDS = new ClassValue<>() {
        @Override
        protected String computeValue(Class<?> scopeClass) {
            try {
                return (String) scopeClass.getField("CLASS_ID")
                        .get(null);
            } catch (ReflectiveOperationException | ClassCastException caught) {
                throw new IllegalStateException(scopeClass.getName() + " declares no public static String CLASS_ID",
                        caught);
            }
        }
    };

    /** The {@code CLASS_ID} the scope class declares (a {@code public static final String}). */
    static String classIdOf(Class<?> scopeClass) {
        return CLASS_IDS.get(scopeClass);
    }

    public String instanceId() {
        return this.instanceId;
    }

    public Scope scope() {
        return this.scope;
    }

    public boolean isReleased() {
        return this.released;
    }

    /** The scope changed: the client needs what changed. */
    public void update() {
        if (!this.released) {
            this.app.markDirty(this);
        }
    }

    /**
     * The client may have lost what it had of the scope (a new connection, a message that did not go): its next
     * writing carries it whole.
     */
    public void resend() {
        this.wholeDue.set(true);
    }

    /**
     * The client's copy may differ from the scope (what it sent was not taken, and it shows what the user typed): the
     * whole scope goes again, as the host has it, in the next message.
     */
    public void redraw() {
        this.resend();
        this.update();
    }

    /**
     * Lets go of this view: the scope no longer tells it of changes, the client is told to drop it, and so are the
     * views it referred to that no other view refers to.
     */
    public void release() {
        if (this.released) {
            return;
        }
        this.released = true;
        this.scope.clearUpdater(this.updater);
        this.app.forgetView(this);
        this.app.removeView(this.instanceId);
        var gone = this.allChildren();
        this.children.clear();
        for (var child : gone) {
            child.dropHolder(this);
        }
    }

    private Set<RemoteViewImpl> allChildren() {
        var all = new LinkedHashSet<RemoteViewImpl>();
        this.children.values().forEach(all::addAll);
        return all;
    }

    private void dropHolder(RemoteViewImpl holder) {
        this.holders.remove(holder);
        if (this.holders.isEmpty()) {
            this.release();
        }
    }

    public void syncClientToServer(Map<String, Object> formData) {
        this.scope.sync(formData);
    }

    /** Runs an event of the client; {@code count} is how many times it came in the message (the scope runs it once). */
    public void submit(int eventCode, int count, Map<String, Object> formData) {
        this.scope.dispatch(eventCode, formData);
    }

    /**
     * Writes the scope for the client: whole the first time, or when asked; otherwise what changed since the last
     * writing, and nothing at all when nothing did. The views its fields written no longer refer to are released.
     */
    public void writeScope(ExtensibleObjectOutput json) {
        // The stamp is taken before the values are read: a change the writing misses is stamped after it
        var now = Scope.stamp();
        var whole = this.wholeDue.getAndSet(false) || this.sentAt < 0 || this.scope.updatedAt() > this.sentAt;

        var referred = new HashMap<String, Set<RemoteViewImpl>>();
        var fields = new ScopeSerializer(json, (field, inner) -> {
            var child = this.app.viewOf(inner);
            child.holders.add(this);
            referred.computeIfAbsent(field.getName(), _ignored -> new LinkedHashSet<>()).add(child);
            return child.instanceId();
        }).withDownloads(download -> this.app.getRemote().downloadUrlOf(download))
                .write(this.scope, this.instanceId, whole ? -1 : this.sentAt);
        this.sentAt = now;

        var before = this.allChildren();
        if (whole) {
            this.children.clear();
        }
        for (var field : fields) {
            var held = referred.get(field.getName());
            if (held != null) {
                this.children.put(field.getName(), held);
            } else {
                this.children.remove(field.getName());
            }
        }
        var after = this.allChildren();
        for (var child : before) {
            if (!after.contains(child)) {
                child.dropHolder(this);
            }
        }
    }
}
