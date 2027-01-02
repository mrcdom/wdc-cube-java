package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A form's checks: each marked field's mark beside it, at once or once submitted, and the form's states. */
public class FormChecksTest {

    public static class CustomerScope extends Scope {
        public final Event onSave = event(1);
        public final MarkedField<String, String> name = markedField(FormParam.asString("name"), "");
        public final MarkedField<String, String> cpf = markedLiveField(2, FormParam.asString("cpf"), "");
        public final FieldProp<Boolean> marketing = liveField(3, FormParam.of("marketing", Boolean.TRUE::equals), false);
        public final Prop<Boolean> dirty = prop("dirty", false);
    }

    static class CustomerPresenter extends AbstractCubePresenter<GuardedActionTest.RecordingApp, CustomerScope> {

        final FormChecks<String> form = this.<String>formChecks()
                .onSubmit(this.scope.name, CustomerPresenter::required)
                .onSubmit(this.scope.cpf, CustomerPresenter::required)
                .atOnce(this.scope.cpf, CustomerPresenter::checkDigit)
                .tracks(this.scope.marketing)
                .changedIn(this.scope.dirty);

        boolean saved;
        RuntimeException reactionFails;

        CustomerPresenter(GuardedActionTest.RecordingApp app) {
            this(app, new CustomerScope());
        }

        CustomerPresenter(GuardedActionTest.RecordingApp app, CustomerScope scope) {
            super(app, scope);
            this.scope.onSave.bind(this::onSave);
            this.scope.cpf.onInput(this::onCpf);
        }

        private void onSave() {
            this.saved = this.form.submit();
        }

        private void onCpf(String typed) {
            if (this.reactionFails != null) {
                throw this.reactionFails;
            }
            this.scope.cpf.set(typed.replaceAll("\\D", ""));
        }

        private static String required(String value) {
            return value.isBlank() ? "required" : null;
        }

        private static String checkDigit(String cpf) {
            return cpf.length() == 11 && !cpf.endsWith("0") ? "wrong digit" : null;
        }
    }

    @Test
    public void aWrongValueIsMarkedAtOnce_aRequiredFieldOnlyOnceSubmitted() {
        var p = new CustomerPresenter(new GuardedActionTest.RecordingApp());
        var s = p.scope;

        s.cpf.input("123.456.789-01");
        assertEquals("The reaction ran first: the check reads the value it kept", "12345678901", s.cpf.get());
        assertEquals("wrong digit", s.cpf.error.get());
        assertNull("Nothing required is marked before a submit", s.name.error.get());

        s.cpf.input("");
        assertNull(s.cpf.error.get());

        s.dispatch(1, java.util.Map.of());
        assertFalse(p.saved);
        assertTrue(p.form.isSubmitted());
        assertEquals("required", s.name.error.get());
        assertEquals("The first of a field's checks that finds something", "required", s.cpf.error.get());

        s.name.input("Ana");
        assertNull("Once submitted, an input marks again", s.name.error.get());
        s.cpf.input("12345678900");
        assertNull(s.cpf.error.get());
        assertTrue(p.form.valid());

        s.dispatch(1, java.util.Map.of());
        assertTrue(p.saved);
    }

    @Test
    public void anInputMakesTheFormChanged_andAResetTakesItBack() {
        var p = new CustomerPresenter(new GuardedActionTest.RecordingApp());
        var s = p.scope;

        assertFalse(p.form.isChanged());
        s.marketing.input(true);
        assertTrue("A tracked field with no checks counts", p.form.isChanged());
        assertEquals("The view reads it in the prop it is kept in", Boolean.TRUE, s.dirty.get());

        p.form.submit();
        assertEquals("required", s.name.error.get());

        p.form.reset();
        assertFalse(p.form.isChanged());
        assertFalse(p.form.isSubmitted());
        assertEquals(Boolean.FALSE, s.dirty.get());
        assertNull("A new draft is marked again, not strictly", s.name.error.get());

        p.form.markChanged();
        assertTrue("What changes outside the fields says so", p.form.isChanged());
    }

    /** The value typed stays on the screen: the mark and the form's changed are about it, not about the one before. */
    @Test
    public void aReactionThatFails_isTold_andTheFormIsStillMarkedFromTheValueTyped() {
        var app = new GuardedActionTest.RecordingApp();
        var p = new CustomerPresenter(app);
        var s = p.scope;
        s.cpf.input("12345678901");
        assertEquals("wrong digit", s.cpf.error.get());
        p.form.reset();
        p.reactionFails = new IllegalStateException("the reaction failed");

        s.cpf.input("12345678900");

        assertEquals("12345678900", s.cpf.get());
        assertNull("The mark of the value before is gone", s.cpf.error.get());
        assertTrue(p.form.isChanged());
        assertEquals(java.util.List.of(p.reactionFails), app.failures);
    }

    @Test
    public void whatThePresenterSets_isMarkedWhenItSaysSo() {
        var p = new CustomerPresenter(new GuardedActionTest.RecordingApp());
        var s = p.scope;

        s.cpf.set("12345678901");
        assertNull("Setting is no input", s.cpf.error.get());
        assertFalse(p.form.isChanged());

        p.form.check();
        assertEquals("wrong digit", s.cpf.error.get());
        assertFalse("valid() runs every check as after a submit", p.form.valid());
        assertNull("and marks nothing", s.name.error.get());
    }

    @Test
    public void aPropOfAnotherScope_isRefused_whateverItIsFor() {
        var p = new CustomerPresenter(new GuardedActionTest.RecordingApp());
        var other = new CustomerScope();
        FormChecks<String> form = p.formChecks();

        var failure = assertThrows(IllegalArgumentException.class, () -> form.atOnce(other.name, v -> null));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("is not a prop of CustomerScope"));
        assertThrows(IllegalArgumentException.class, () -> form.tracks(other.marketing));
        assertThrows(IllegalArgumentException.class, () -> form.changedIn(other.dirty));
    }

    @Test
    public void aReleasedPresentersForm_followsTheScopeNoLonger() {
        var app = new GuardedActionTest.RecordingApp();
        var scope = new CustomerScope();
        var p = new CustomerPresenter(app, scope);
        FormChecks<String> own = p.<String>formChecks()
                .tracks(scope.marketing);

        p.leave();
        var next = new CustomerPresenter(app, scope);
        scope.marketing.input(true);

        assertTrue("the next presenter's form follows the scope", next.form.isChanged());
        assertFalse("the released one's does not", own.isChanged());
    }

    @Test
    public void aMark_isNamedAfterItsField() {
        var s = new CustomerScope();
        assertEquals("CustomerScope.cpfError", s.nameOf(s.cpf.error));
    }
}
