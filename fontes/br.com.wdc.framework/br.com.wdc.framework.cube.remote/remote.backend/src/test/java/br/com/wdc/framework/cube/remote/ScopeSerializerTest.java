package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.stream.JsonWriter;

import br.com.wdc.framework.commons.gson.JsonExtensibleObjectOutput;
import br.com.wdc.framework.cube.PresenterBase;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/**
 * What the serializer writes of a scope's values: a record by its components, a structure by its public fields, each
 * read through getters prepared once per class.
 */
public class ScopeSerializerTest {

    /** A record of a class that is not public. */
    record Line(long id, String name, String note) {
    }

    /** A structure of a class that is not public: its public fields go, in their order. */
    static final class Tag {
        public String label;
        public int uses;
        public transient String cached = "never";
    }

    public static final class ListScope extends Scope {
        public final Prop<List<Line>> lines = prop("lines", List.of());
        public final Prop<Tag> tag = prop("tag");
        public final Prop<String> title = prop("title", "Lines");
    }

    /** A tab's presenter, which no client is sent. */
    static final class TabPresenter implements PresenterBase {
        @Override
        public Scope scope() {
            return null;
        }
    }

    /** A structure that may hold itself. */
    static final class Node {
        public Object next;
    }

    public static final class AnyScope extends Scope {
        public final Prop<Object> value = prop("value");
    }

    private static String failureOf(Object value) {
        var scope = new AnyScope();
        scope.value.set(value);
        return assertThrows(IllegalStateException.class, () -> write(scope, -1)).getMessage();
    }

    @Test
    public void whatIsNoData_failsNamingTheProp_atAnyDepth() {
        assertEquals("AnyScope.value cannot be written: it holds a TabPresenter, which is no data",
                failureOf(Map.of("data", List.of(new TabPresenter()))));
        assertEquals("AnyScope.value cannot be written: it holds a ListScope, which is no data",
                failureOf(Map.of("data", new ListScope())));
    }

    @Test
    public void aValueThatLeadsBackToItself_failsNamingTheProp() {
        var node = new Node();
        node.next = List.of(Map.of("again", node));
        assertEquals("AnyScope.value cannot be written: a Node leads back to itself", failureOf(node));
    }

    @Test
    public void theSameValueTwice_sideBySide_isWrittenTwice() {
        var line = new Line(1, "Rex", null);
        var scope = new AnyScope();
        scope.value.set(List.of(line, line));
        assertEquals("{\"#\":\"v1\",\"value\":[{\"id\":1,\"name\":\"Rex\"},{\"id\":1,\"name\":\"Rex\"}]}", write(scope, -1));
    }

    private static String write(Scope scope, long since) {
        var out = new StringWriter();
        var json = new JsonExtensibleObjectOutput(new JsonWriter(out));
        new ScopeSerializer(json, (field, inner) -> null).write(scope, "v1", since);
        json.flush();
        return out.toString();
    }

    @Test
    public void aRecord_andAStructure_ofClassesThatAreNotPublic_goByTheirMembers_andANullOneIsLeftOut() {
        var scope = new ListScope();
        var tag = new Tag();
        tag.label = "dogs";
        tag.uses = 3;
        scope.lines.setSilently(List.of(new Line(1, "Rex", null), new Line(2, "Bob", "old")));
        scope.tag.setSilently(tag);

        assertEquals("{\"#\":\"v1\",\"lines\":[{\"id\":1,\"name\":\"Rex\"},{\"id\":2,\"name\":\"Bob\",\"note\":\"old\"}],"
                + "\"tag\":{\"label\":\"dogs\",\"uses\":3},\"title\":\"Lines\"}", write(scope, -1));
    }

    @Test
    public void aClassWrittenAgain_isWrittenTheSame_andAPatchCarriesOnlyWhatChanged() {
        var first = new ListScope();
        var second = new ListScope();
        assertEquals(write(first, -1), write(second, -1));

        var since = Scope.stamp();
        second.title.set("More lines");
        assertEquals("{\"#\":\"v1\",\"~\":true,\"title\":\"More lines\"}", write(second, since));
    }
}
