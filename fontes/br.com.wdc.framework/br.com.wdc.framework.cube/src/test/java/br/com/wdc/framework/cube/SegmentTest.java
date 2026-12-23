package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

public class SegmentTest {

    // ── Helper ─────────────────────────────────────────────────────────

    /** What a rendering technology hands a scope it draws: counts the redraws asked of it. */
    static class Drawing implements Runnable {
        int updates;

        @Override
        public void run() {
            updates++;
        }
    }

    static class PageScope extends Scope {

        static class PanelScope extends Scope {
            final Prop<Integer> page = prop(0);
            final EventOf<Integer> onPageChange = eventOf(2, FormParam.asInt("p.page"));
        }

        final Prop<PanelScope> panel = prop();
    }

    static class PagePresenter extends AbstractCubePresenter<GuardedActionTest.RecordingApp, PageScope> {

        final PageScope.PanelScope panel = new PageScope.PanelScope();
        final Drawing pageDrawing = new Drawing();
        final Drawing panelDrawing = new Drawing();

        PagePresenter() {
            super(new GuardedActionTest.RecordingApp(), new PageScope());
            panel.onPageChange.bind(panel.page::set);
            scope.panel.set(panel);
            // The rendering technology draws the presenter's scope; the panel only when the page's drawing asks
            scope.setUpdater(pageDrawing);
        }
    }

    // ── Tests ──────────────────────────────────────────────────────────

    @Test
    public void untilSomethingDrawsItAChangeInTheSegmentRedrawsNothing() {
        var p = new PagePresenter();

        p.panel.page.set(3);

        assertEquals("The owner is not redrawn: its drawing draws the segment as it is", 0, p.pageDrawing.updates);
        assertEquals(Integer.valueOf(3), p.panel.page.get());
    }

    @Test
    public void onceDrawnAChangeInTheSegmentRedrawsOnlyWhatDrawsIt() {
        var p = new PagePresenter();
        p.panel.setUpdater(p.panelDrawing);

        p.panel.page.set(3);

        assertEquals(1, p.panelDrawing.updates);
        assertEquals("The owner is not redrawn", 0, p.pageDrawing.updates);
    }

    @Test
    public void whenNothingDrawsItAnyMoreAChangeRedrawsNoOne() {
        var p = new PagePresenter();
        p.panel.setUpdater(p.panelDrawing);

        p.panel.clearUpdater(p.panelDrawing);
        p.panel.page.set(3);

        assertEquals(0, p.panelDrawing.updates);
        assertEquals(0, p.pageDrawing.updates);
    }

    static class ListScope extends Scope {
        final Prop<PageScope.PanelScope> first = prop(new PageScope.PanelScope());
        final ScopesProp<PageScope.PanelScope> rows = scopes();
        final Prop<List<PageScope.PanelScope>> plain = prop(List.of());
    }

    static class MadeWithScopes extends Scope {
        final Prop<List<PageScope.PanelScope>> plain = prop(List.of(new PageScope.PanelScope()));
    }

    @Test
    public void aPlainProp_refusesAListOfScopes_byTheFieldsName_whenSetAndWhenMade() {
        var scope = new ListScope();

        var refused = assertThrows(IllegalArgumentException.class,
                () -> scope.plain.set(List.of(new PageScope.PanelScope())));
        assertEquals("ListScope.plain holds scopes in a list: declare it with scopes()", refused.getMessage());
        assertEquals(List.of(), scope.plain.get());

        var made = assertThrows(IllegalArgumentException.class, MadeWithScopes::new);
        assertTrue(made.getMessage(), made.getMessage().endsWith("holds scopes in a list: declare it with scopes()"));
    }

    @Test
    public void theScopesItsPropsHold_belongToTheOwnersApplication_aloneOrInACollection() {
        var app = new GuardedActionTest.RecordingApp();
        var scope = new ListScope();
        var row = new PageScope.PanelScope();

        scope.attach(app);
        scope.rows.set(List.of(row));

        assertSame("one it started with", app, scope.first.get().application());
        assertSame("one that came in a list", app, row.application());
        assertNull("one in no prop", new PageScope.PanelScope().application());
    }

    @Test
    public void clearingSomeoneElsesUpdaterKeepsTheCurrentOne() {
        var p = new PagePresenter();
        var stale = new Drawing();
        p.panel.setUpdater(p.panelDrawing);

        p.panel.clearUpdater(stale);
        p.panel.page.set(3);

        assertEquals("A drawing that already went does not take the new one's place", 1, p.panelDrawing.updates);
    }

    @Test
    public void theSegmentsSkeletonDispatchesToTheActionsBoundOnIt() throws Exception {
        var p = new PagePresenter();
        var skeleton = p.panel.skeleton("abcdef123456");

        skeleton.submit(2, 1, Map.of("p.page", "4"));

        assertEquals("abcdef123456", skeleton.classId());
        assertEquals(Integer.valueOf(4), p.panel.page.get());
        assertThrows(IllegalArgumentException.class, () -> skeleton.submit(9, 1, Map.of()));
    }
}
