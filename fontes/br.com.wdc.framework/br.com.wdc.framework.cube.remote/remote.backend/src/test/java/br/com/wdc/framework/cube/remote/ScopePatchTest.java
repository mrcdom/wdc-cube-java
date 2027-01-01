package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
import br.com.wdc.framework.cube.ErrorProp;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.MarkedField;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.ScopesProp;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.remote.RemoteViewReleaseTest.FakeApp;

/**
 * A view writes its scope whole the first time, and after that only the props changed since the writing before (a
 * patch, {@code "~": true}); the whole scope goes again when the presenter asks for it and when the client may have
 * lost it.
 */
public class ScopePatchTest {

    // ── Helper ─────────────────────────────────────────────────────────

    public static class PageScope extends Scope {
        public static final String CLASS_ID = "page";
        public final Prop<String> title = prop("title", "Products");
        public final Prop<Integer> count = prop("count", 0);
        public final Prop<Boolean> busy = prop("busy", false);
        public final Prop<Scope> content = prop("content");
        public final ScopesProp<RowScope> rows = scopes("rows");
    }

    public static class RowScope extends Scope {
        public static final String CLASS_ID = "row";
        public final Prop<String> name = prop("name");
    }

    /** A scope with a field that is not a prop: nothing tells when it changed, so every writing carries it. */
    public static class PlainScope extends Scope {
        public static final String CLASS_ID = "plain";
        public final Prop<Integer> count = prop("count", 0);
        public String note = "a";
    }

    /** A scope with the error it shows. */
    public static class FormScope extends Scope {
        public static final String CLASS_ID = "form";
        public final ErrorProp<String> error = errorProp("error");
    }

    /** A structure as a record, with a component that may be null. */
    public record Line(String name, String image, int quantity) {
    }

    /** A scope that carries a record. */
    public static class LineScope extends Scope {
        public static final String CLASS_ID = "line";
        public final Prop<Line> line = prop("line");
    }

    public enum Size {
        SMALL, LARGE
    }

    /** A scope that carries an enum. */
    public static class SizeScope extends Scope {
        public static final String CLASS_ID = "size";
        public final Prop<Size> size = prop("size", Size.LARGE);
    }

    /** A scope that carries a day, a moment and a time. */
    public static class DayScope extends Scope {
        public static final String CLASS_ID = "day";
        public final Prop<java.time.LocalDate> day = prop("day", java.time.LocalDate.of(2026, 12, 29));
        public final Prop<java.time.LocalDateTime> at = prop("at", java.time.LocalDateTime.of(2026, 12, 29, 9, 30));
        public final Prop<java.time.LocalTime> opens = prop("opens", java.time.LocalTime.of(8, 0));
    }

    public static class MarkedScope extends Scope {
        public static final String CLASS_ID = "marked";
        public final MarkedField<String, String> cpf = markedField(FormParam.asString("cpf"), "");
    }

    /** Writes the view of {@code scope}; {@code null} when nothing was written. */
    private static JsonObject write(RemoteViewImpl view) {
        var json = new JsonStreamWriter();
        view.writeScope(json);
        var text = json.result();
        return text.isEmpty() ? null : JsonParser.parseString(text).getAsJsonObject();
    }

    private static Set<String> fieldsOf(JsonObject written) {
        return written.keySet();
    }

    // ── Tests ──────────────────────────────────────────────────────────

    @Test
    public void theFirstWritingIsWhole() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);

        var written = write(view);

        assertFalse(written.has("~"));
        assertEquals("Products", written.get("title").getAsString());
        assertEquals(0, written.get("count").getAsInt());
        assertEquals(false, written.get("busy").getAsBoolean());
        assertTrue(written.get("rowsViewIds").getAsJsonArray().isEmpty());
    }

    @Test
    public void afterItOnlyWhatChangedGoes_asAPatch() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);

        page.count.set(3);
        var written = write(view);

        assertEquals(Set.of("#", "~", "count"), fieldsOf(written));
        assertTrue(written.get("~").getAsBoolean());
        assertEquals(view.instanceId(), written.get("#").getAsString());
        assertEquals(3, written.get("count").getAsInt());
    }

    @Test
    public void whenNothingChangedNothingIsWritten() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);

        assertEquals(null, write(view));

        page.count.set(0); // the same value: no change
        assertEquals(null, write(view));
    }

    @Test
    public void aValueThatWentAwayGoesAsNull_underTheNameItWentBy() {
        var app = new FakeApp();
        var page = new PageScope();
        page.content.set(new RowScope());
        var view = app.viewOf(page);
        write(view);

        page.title.set("   ");
        page.content.set(null);
        var written = write(view);

        assertEquals(Set.of("#", "~", "title", "contentViewId"), fieldsOf(written));
        assertEquals(JsonNull.INSTANCE, written.get("title"));
        assertEquals(JsonNull.INSTANCE, written.get("contentViewId"));
    }

    @Test
    public void aSilentWriteDoesNotGo() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);

        page.title.setSilently("typed by the user");

        assertEquals(null, write(view));
    }

    @Test
    public void aTouchedPropGoesAlone_withTheValueItHolds() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);

        page.title.touch();
        var written = write(view);

        assertEquals(Set.of("#", "~", "title"), fieldsOf(written));
        assertEquals("Products", written.get("title").getAsString());
    }

    @Test
    public void anUpdateOfTheWholeScopeWritesItWhole() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);

        page.changed();
        var written = write(view);

        assertFalse(written.has("~"));
        assertTrue(written.has("title"));
        assertTrue(written.has("count"));
    }

    @Test
    public void aResendMakesTheNextWritingWhole_withoutAskingForOne() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);
        app.dirty.clear();

        view.resend();

        assertFalse(app.dirty.contains(view));
        var written = write(view);
        assertFalse(written.has("~"));
        assertTrue(written.has("title"));
    }

    @Test
    public void aRedrawWritesItWhole() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);

        view.redraw();
        var written = write(view);

        assertTrue(app.dirty.contains(view));
        assertFalse(written.has("~"));
        assertTrue(written.has("title"));
    }

    @Test
    public void aFieldThatIsNotAProp_neverGoes() {
        var app = new FakeApp();
        var plain = new PlainScope();
        var view = app.viewOf(plain);
        assertFalse("not in the whole scope", write(view).has("note"));

        plain.count.set(1);
        var written = write(view);

        assertEquals(Set.of("#", "~", "count"), fieldsOf(written));
    }

    @Test
    public void theViewsOfFieldsAPatchDoesNotCarryStay() {
        var app = new FakeApp();
        var page = new PageScope();
        var panel = new RowScope();
        var row = new RowScope();
        page.content.set(panel);
        page.rows.set(List.of(row));
        var view = app.viewOf(page);
        write(view);
        var panelView = app.views.get(panel);
        var rowView = app.views.get(row);

        page.rows.set(List.of());
        write(view);

        assertTrue(rowView.isReleased());
        assertFalse(panelView.isReleased());
        assertEquals(List.of(rowView.instanceId()), app.released);
    }

    @Test
    public void aRowSetAgainIsReferredToByTheSameView() {
        var app = new FakeApp();
        var page = new PageScope();
        var first = new RowScope();
        var second = new RowScope();
        page.rows.set(List.of(first));
        var view = app.viewOf(page);
        write(view);
        var firstView = app.views.get(first);

        page.rows.set(List.of(first, second));
        var written = write(view);

        assertFalse(firstView.isReleased());
        var ids = written.get("rowsViewIds").getAsJsonArray();
        assertEquals(firstView.instanceId(), ids.get(0).getAsString());
        assertEquals(app.views.get(second).instanceId(), ids.get(1).getAsString());
    }

    @Test
    public void aChangeMadeAfterAWritingGoesInTheNext() {
        var app = new FakeApp();
        var page = new PageScope();
        var view = app.viewOf(page);
        write(view);
        page.count.set(1);
        write(view);

        page.busy.set(true);
        var written = write(view);

        assertEquals(Set.of("#", "~", "busy"), fieldsOf(written));
    }

    @Test
    public void theErrorGoesAsItsCodeAndMessage_andItsClearAsNull() {
        var app = new FakeApp();
        var form = new FormScope();
        var view = app.viewOf(form);
        write(view);

        form.error.set(3, "not found");
        var set = write(view).getAsJsonObject("error");
        assertEquals(3, set.get("code").getAsInt());
        assertEquals("not found", set.get("message").getAsString());

        form.error.clear();
        assertEquals(JsonNull.INSTANCE, write(view).get("error"));
    }

    @Test
    public void aNullComponentOfARecord_isLeftOut_asANullFieldOfAClassIs() {
        var app = new FakeApp();
        var scope = new LineScope();
        scope.line.set(new Line("Ball", null, 2));
        var view = app.viewOf(scope);

        var line = write(view).getAsJsonObject("line");

        assertEquals(Set.of("name", "quantity"), line.keySet());
    }

    @Test
    public void anEnum_goesByTheNameOfItsConstant() {
        var app = new FakeApp();
        var view = app.viewOf(new SizeScope());

        assertEquals("LARGE", write(view).get("size")
                .getAsString());
    }

    @Test
    public void aDayAMomentAndATime_goAsOneIsoTextEach_withTheirSeconds() {
        var app = new FakeApp();
        var json = write(app.viewOf(new DayScope()));

        assertEquals("2026-12-29", json.get("day")
                .getAsString());
        assertEquals("2026-12-29T09:30:00", json.get("at")
                .getAsString());
        assertEquals("08:00:00", json.get("opens")
                .getAsString());
    }

    @Test
    public void aFieldsMark_goesBesideIt_andAloneInAPatchWhenOnlyItChanged() {
        var app = new FakeApp();
        var scope = new MarkedScope();
        var view = app.viewOf(scope);

        var whole = write(view);
        assertFalse("No mark, nothing in the whole scope", whole.has("cpfError"));

        scope.cpf.error.set("wrong digit");
        var patch = write(view);
        assertTrue(patch.has("~"));
        assertEquals(Set.of("#", "~", "cpfError"), fieldsOf(patch));
        assertEquals("wrong digit", patch.get("cpfError")
                .getAsString());

        scope.cpf.error.set(null);
        var cleared = write(view);
        assertTrue("A mark taken away goes as none", cleared.get("cpfError")
                .isJsonNull());
    }
}
