package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

/**
 * A prop is declared with its name, the property's: the scope refuses none and one given twice, and the reading the
 * generator of the view contract runs refuses one that is not its property's or that no public field holds.
 */
public class PropNameTest {

    public static final class NamedScope extends Scope {
        public final Prop<String> title = prop("title", "Pets");
        public final ScopesProp<Scope> rows = scopes("rows");
        public final MarkedField<String, String> cpf = markedField(FormParam.asString("cpf"), "");
    }

    public static final class MisnamedScope extends Scope {
        public final Prop<String> title = prop("heading", "Pets");
    }

    public static final class HiddenScope extends Scope {
        final Prop<String> title = prop("title", "Pets");
    }

    @Test
    public void eachProp_goesByTheNameItWasDeclaredWith_aMarkByItsFields() {
        var scope = new NamedScope();
        assertEquals("title", scope.title.name());
        assertEquals("rows", scope.rows.name());
        assertEquals("cpf", scope.cpf.name());
        assertEquals("cpfError", scope.cpf.error.name());
        assertEquals("NamedScope.cpfError", scope.nameOf(scope.cpf.error));
        DeclaredEvents.fieldsOf(NamedScope.class);
    }

    @Test
    public void aPropWithNoName_isRefused() {
        var e = assertThrows(IllegalArgumentException.class, () -> new Scope() {
            @SuppressWarnings("unused")
            public final Prop<String> title = prop(" ");
        });
        assertEquals(" declares a prop with no name: a prop is declared with the property's name, prop(\"title\")",
                e.getMessage());
    }

    @Test
    public void aNameGivenTwice_isRefused() {
        var e = assertThrows(IllegalArgumentException.class, () -> new Scope() {
            @SuppressWarnings("unused")
            public final Prop<String> first = prop("title");
            @SuppressWarnings("unused")
            public final Prop<String> second = prop("title");
        });
        assertEquals(".title is declared twice: each prop goes to the client by its own name", e.getMessage());
    }

    @Test
    public void aNameThatIsNotTheProperty_s_isRefusedByTheReading() {
        var e = assertThrows(IllegalStateException.class, () -> DeclaredEvents.of(MisnamedScope.class));
        assertEquals("MisnamedScope.title is declared as \"heading\": a prop is declared with its property's name, "
                + "\"title\"", e.getMessage());
    }

    @Test
    public void aPropNoPublicFieldHolds_isRefusedByTheReading() {
        var e = assertThrows(IllegalStateException.class, () -> DeclaredEvents.of(HiddenScope.class));
        assertEquals("HiddenScope.title is a prop, which goes to the client: declare it public", e.getMessage());
    }

    @Test
    public void aForm_sOwnState_hasNoName() {
        var prop = new Prop<Boolean>(new NamedScope(), null, false, false);
        assertNull(prop.name());
    }
}
