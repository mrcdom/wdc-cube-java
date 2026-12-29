package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.EmptyScope;
import br.com.wdc.framework.cube.FieldProp;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * A form's fields over the remote channel: one that goes with the next event comes in that event's message, of any
 * view, and is applied before the event runs; a live one comes as its own silent event.
 */
public class FormFieldsTest {

    public static class AddressScope extends Scope {
        public final FieldProp<String> street = field(FormParam.asString("p.street"), "");
        public final FieldProp<String> cep = liveField(2, FormParam.asString("p.cep"), "");
    }

    static final class AddressPresenter extends AbstractCubePresenter<FakeApp, AddressScope> {

        final List<String> calls = new ArrayList<>();

        AddressPresenter(FakeApp app) {
            super(app, new AddressScope());
            scope.street.onInput(this::onStreet);
            scope.cep.onInput(this::onCep);
        }

        private void onStreet(String street) {
            calls.add("street " + street);
        }

        private void onCep(String cep) {
            calls.add("cep " + cep);
            scope.cep.set(cep.replace("-", ""));
        }
    }

    @Test
    public void aFieldComesWithTheNextEventOfAnyView_andIsAppliedBeforeItRuns() throws Exception {
        var app = new FakeApp();
        var support = HostActionsOneAtATimeTest.supportOf(app);
        var presenter = new AddressPresenter(app);
        var form = new RemoteViewImpl(app, presenter.scope, "form");
        support.putView(form);
        var other = new RemoteViewImpl(app, new EmptyScope(), "save") {
            @Override
            public void submit(int eventCode, int eventQtde, Map<String, Object> formData) {
                presenter.calls.add("save with " + presenter.scope.street.get());
            }
        };
        support.putView(other);

        support.sendResponse(Map.of("requestId", 1.0, form.instanceId(), Map.of("p.street", "Main St"), "event",
                List.of(other.instanceId() + ":1")));

        assertEquals(List.of("street Main St", "save with Main St"), presenter.calls);
    }

    @Test
    public void aLiveFieldComesAsItsOwnEvent() throws Exception {
        var app = new FakeApp();
        var support = HostActionsOneAtATimeTest.supportOf(app);
        var presenter = new AddressPresenter(app);
        var form = new RemoteViewImpl(app, presenter.scope, "form");
        support.putView(form);

        support.sendResponse(Map.of("requestId", 1.0, form.instanceId(), Map.of("p.cep", "01310-100"), "event",
                List.of(form.instanceId() + ":2")));

        assertEquals(List.of("cep 01310-100"), presenter.calls);
        assertEquals("01310100", presenter.scope.cep.get());
    }
}
