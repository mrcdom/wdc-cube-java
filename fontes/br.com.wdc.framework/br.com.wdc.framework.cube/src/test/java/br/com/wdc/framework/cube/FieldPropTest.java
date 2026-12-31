package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class FieldPropTest {

    public static class AddressScope extends Scope {
        public final Event onSave = event(1);
        public final FieldProp<String> street = field(FormParam.asString("street"), "");
        public final FieldProp<String> cep = liveField(2, FormParam.asString("cep"), "");
        public final FieldProp<Integer> number = field(FormParam.asInt("number"), null);
    }

    static class AddressPresenter extends AbstractCubePresenter<GuardedActionTest.RecordingApp, AddressScope> {

        final List<String> calls = new ArrayList<>();

        AddressPresenter(GuardedActionTest.RecordingApp app, AddressScope scope) {
            super(app, scope);
            scope.onSave.bind(this::onSave);
            scope.cep.onInput(this::onCep);
            scope.street.onInput(this::onStreet);
        }

        private void onSave() {
            calls.add("save " + scope.street.get() + " " + scope.number.get());
        }

        private void onCep(String cep) {
            calls.add("cep " + cep);
            var digits = cep.replaceAll("\\D", "");
            if (digits.equals("boom")) {
                throw new IllegalStateException("boom");
            }
            scope.cep.set(digits);
        }

        private void onStreet(String street) {
            calls.add("street " + street);
            if (street.equals("fails")) {
                throw new IllegalStateException("fails");
            }
        }

        void letGo() {
            markReleased();
        }
    }

    @Test
    public void aFieldGoesWithTheNextEvent_heldWithoutARedraw_andItsReactionRunsOnAChange() {
        var app = new GuardedActionTest.RecordingApp();
        var p = new AddressPresenter(app, new AddressScope());
        var scope = p.scope;

        scope.sync(Map.of("street", "Main St", "number", "7"));
        scope.dispatch(1, Map.of());

        assertEquals(List.of("street Main St", "save Main St 7"), p.calls);
        assertEquals("What the user typed is not drawn again: the view shows it", 0, scope.street.changedAt());
        assertEquals(0, scope.number.changedAt());

        scope.sync(Map.of("street", "Main St"));
        scope.sync(Map.of());
        assertEquals("The same value, or none, runs no reaction", 2, p.calls.size());
        assertEquals(Integer.valueOf(7), scope.number.get());
    }

    @Test
    public void aLiveFieldGoesAsItsOwnSilentEvent_andWhatTheReactionWritesBackGoesOut() {
        var app = new GuardedActionTest.RecordingApp();
        var p = new AddressPresenter(app, new AddressScope());
        var scope = p.scope;

        var event = scope.events()
                .stream()
                .filter(e -> e.code() == 2)
                .findFirst()
                .orElseThrow();
        assertTrue(event.isSilent());
        assertEquals(List.of("cep"), event.params());

        scope.sync(Map.of("cep", "123"));
        assertEquals("A live field is not read with the next event", List.of(), p.calls);

        scope.dispatch(2, Map.of("cep", "01310-100"));
        assertEquals(List.of("cep 01310-100"), p.calls);
        assertEquals("01310100", scope.cep.get());
        assertTrue("A value normalized goes out as a prop's change", scope.cep.changedAt() > 0);

        var stamped = scope.cep.changedAt();
        scope.dispatch(2, Map.of("cep", "01310100"));
        assertEquals("The value the host holds already runs no reaction", 1, p.calls.size());
        assertEquals(stamped, scope.cep.changedAt());
    }

    @Test
    public void aReactionThatFails_isTheActionsFailure() {
        var app = new GuardedActionTest.RecordingApp();
        var p = new AddressPresenter(app, new AddressScope());

        p.scope.street.input("fails");

        assertEquals(1, app.failures.size());
        assertEquals("fails", p.scope.street.get());
    }

    @Test
    public void aReleasedPresenterLetsGoOfItsReactions_theNextOneBindsThemAgain() {
        var app = new GuardedActionTest.RecordingApp();
        var scope = new AddressScope();
        var first = new AddressPresenter(app, scope);
        first.letGo();

        var second = new AddressPresenter(app, scope);
        scope.dispatch(2, Map.of("cep", "1-2"));

        assertEquals(List.of(), first.calls);
        assertEquals(List.of("cep 1-2"), second.calls);
    }

    @Test
    public void aReactionIsBoundOnce_andAValueThatDoesNotDecodeIsTheClientsMistake() {
        var app = new GuardedActionTest.RecordingApp();
        var p = new AddressPresenter(app, new AddressScope());

        assertThrows(IllegalStateException.class, () -> p.scope.cep.onInput(v -> {
        }));
        assertThrows(ClientInputException.class, () -> p.scope.sync(Map.of("number", "seven")));
        assertNull(p.scope.number.get());
    }

    public static class ClashingScope extends Scope {
        public final EventOf<String> onSearch = eventOf(1, FormParam.asString("street"));
        public final FieldProp<String> street = field(FormParam.asString("street"), "");
    }

    @Test
    public void aFieldWithTheNameOfAValueAnEventReads_isTheApplicationsMistake() {
        var scope = new ClashingScope();
        assertThrows(IllegalStateException.class, () -> scope.sync(Map.of()));
    }

    @Test
    public void aFormIsTakenWhole_orNotAtAll() {
        var app = new GuardedActionTest.RecordingApp();
        var p = new AddressPresenter(app, new AddressScope());

        assertThrows("a name no field and no event reads", ClientInputException.class, () -> p.scope.sync(Map.of(
                "street", "Main St", "city", "Springfield")));
        assertEquals("nothing of that form is taken", "", p.scope.street.get());

        var form = new java.util.LinkedHashMap<String, Object>();
        form.put("street", "Main St");
        form.put("number", "seven");
        assertThrows("a value that does not decode", ClientInputException.class, () -> p.scope.sync(form));
        assertEquals("the field before it is not taken either", "", p.scope.street.get());

        p.scope.sync(Map.of("street", "Main St", "cep", "123"));
        assertEquals("a live field's name is the form's too", "Main St", p.scope.street.get());
    }

    @Test
    public void aLiveFieldsCodeIsTheScopes_asAnEventsIs() {
        class Twice extends Scope {
            final Event onSave = event(1);
            final FieldProp<String> cep = liveField(1, FormParam.asString("cep"), "");
        }
        assertThrows(IllegalStateException.class, Twice::new);
    }

    public static class Prefixed extends Scope {
        public final FieldProp<String> street = field(FormParam.asString("p.street"), "");
    }

    @Test
    public void aFieldGoesInTheFormDataUnderItsOwnName_notAsAnEventsParameter() {
        var failure = assertThrows(IllegalStateException.class, () -> DeclaredEvents.fieldsOf(Prefixed.class));
        assertTrue(failure.getMessage(), failure.getMessage().contains("under its own name, street, not p.street"));
    }

    @Test
    public void aScopesDeclarations_areCheckedWhenItFirstBelongsToAnApplication() {
        var app = new GuardedActionTest.RecordingApp();

        var named = assertThrows(IllegalStateException.class, () -> new Prefixed().attach(app));
        assertTrue(named.getMessage(), named.getMessage()
                .contains("Prefixed.street goes in the form data as p.street"));
        assertThrows("before any sync", IllegalStateException.class, () -> new ClashingScope().attach(app));
    }

    @Test
    public void filesAndAListsOrder_areNoField() {
        class Chosen extends Scope {
            final FieldProp<ChosenFile> photo = field(FormParam.file("photo"), null);
        }
        class Sorted extends Scope {
            final FieldProp<java.util.List<br.com.wdc.framework.commons.lang.SortTerm<java.time.DayOfWeek>>> sort = field(
                    FormParam.asSort("sort", java.time.DayOfWeek.class), java.util.List.of());
        }
        assertThrows(IllegalArgumentException.class, Chosen::new);
        assertThrows(IllegalArgumentException.class, Sorted::new);
    }

    @Test
    public void aSecretIsNoField_sinceTheFieldGoesBackWithItsScope() {
        class Secret extends Scope {
            final FieldProp<String> password = field(FormParam.ciphered("p.password"), "");
        }
        assertThrows(IllegalArgumentException.class, Secret::new);
    }

    @Test
    public void theDeclaredFieldsAreRead_inTheOrderOfTheScope_andALiveOnesEventIsNoneOfTheEvents() {
        var fields = DeclaredEvents.fieldsOf(AddressScope.class);

        assertEquals(List.of(new DeclaredEvents.DeclaredField("street", "street", false, false, 0),
                new DeclaredEvents.DeclaredField("cep", "cep", false, true, 2),
                new DeclaredEvents.DeclaredField("number", "number", false, false, 0)), fields);
        assertEquals(List.of(1), List.copyOf(DeclaredEvents.of(AddressScope.class).keySet()));
        assertFalse(new AddressScope().fields().isEmpty());
    }
}
