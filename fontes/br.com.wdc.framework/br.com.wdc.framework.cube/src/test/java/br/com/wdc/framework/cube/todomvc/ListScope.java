package br.com.wdc.framework.cube.todomvc;

import java.util.List;

import br.com.wdc.framework.cube.Action;
import br.com.wdc.framework.cube.ActionOf;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.ScopesProp;
import br.com.wdc.framework.cube.Scope;

/** The todos of one list. */
public final class ListScope extends Scope {

    public final Prop<String> listId = prop("listId");
    public final Prop<String> name = prop("name");
    public final Prop<Boolean> sprint = prop("sprint", false);
    /** The sprint clock (R3); {@code null} off a sprint list. */
    public final Prop<String> clock = prop("clock");
    public final Prop<String> filter = prop("filter", ListKeys.ALL);
    /** The todos are on their way: the view shows the skeleton (R1). */
    public final Prop<Boolean> loading = prop("loading", false);
    /** Which load the list waits for: an answer of another one is dropped (R1). */
    public final Prop<Long> loadToken = prop("loadToken", 0L);
    public final ScopesProp<TodoRowScope> rows = scopes("rows");
    /** What the user is typing in the new todo field: mirrored by the view, no redraw (R4). */
    public final Prop<String> newTodoText = prop("newTodoText", "");
    /** Derived from the rows before each paint (R10). */
    public final Prop<Integer> remaining = prop("remaining", 0);
    public final Prop<Boolean> hasCompleted = prop("hasCompleted", false);
    public final Prop<Boolean> saving = prop("saving", false);
    /** The question waiting for an answer (R5); {@code null} when none is. */
    public final Prop<ConfirmScope> confirm = prop("confirm");
    /** The detail of a todo, over the list. */
    public final Prop<Scope> detail = prop("detail");
    /** The tags shown on the list's header. */
    public final Prop<List<String>> tags = prop("tags", List.of());

    public Action onAdd;
    public Action onSave;
    public ActionOf<String> onFilter;
    public ActionOf<Long> onOpenTodo;

    /** A row of the list: a segment with its own countdown (R7). */
    public static final class TodoRowScope extends Scope {

        public final long id;
        public final Prop<String> title = prop("title");
        public final Prop<Boolean> done = prop("done", false);
        public final Prop<Long> dueAt = prop("dueAt");
        public final Prop<String> countdown = prop("countdown");

        public Action onToggle;
        public Action onDelete;

        public TodoRowScope(long id) {
            this.id = id;
        }
    }

    /** "Are you sure?": the answer comes from another action, the click on the dialog (R5). */
    public static final class ConfirmScope extends Scope {

        public final Prop<String> message = prop("message");

        public ActionOf<Boolean> onAnswer;
    }
}
