package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.cube.EmptyScope;
import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * The events of one message (what the user did while there was no connection, sent all at once) are carried out in the
 * order they come in it. One that comes more than once is submitted once, with how many times.
 */
public class EventOrderTest {

    @Test
    public void theEventsOfAMessage_runInItsOrder() throws Exception {
        var app = new FakeApp();
        var support = HostActionsOneAtATimeTest.supportOf(app);
        var ran = new ArrayList<String>();
        var view = new RemoteViewImpl(app, new EmptyScope(), "list") {
            @Override
            public void submit(int eventCode, int eventQtde, Map<String, Object> formData) {
                ran.add(eventCode + " x" + eventQtde);
            }
        };
        support.putView(view);

        support.sendResponse(Map.of("requestId", 1.0, "event", List.of(
                view.instanceId() + ":9",
                view.instanceId() + ":3",
                view.instanceId() + ":12",
                view.instanceId() + ":3",
                view.instanceId() + ":1",
                view.instanceId() + ":7")));

        assertEquals(List.of("9 x1", "3 x2", "12 x1", "1 x1", "7 x1"), ran);
    }
}
