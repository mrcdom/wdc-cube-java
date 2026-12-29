package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.ViewContract.EventSink;

/**
 * Base of the clients of the store's scopes: each event goes through the emitter its generated {@code <Scope>Contract}
 * has for the scope, over the form and the submit of this client, and the scope is read through the generated {@code State}.
 */
public abstract class StorePresenterClient extends AbstractPresenterClient {

    protected StorePresenterClient(String instanceId, HostClient client) {
        super(instanceId, client);
    }

    /**
     * Sends the event the generated emitter gives the sink, with its form data, and waits for the answer; a value the
     * client ciphers goes ciphered with the key of the socket its request goes on.
     */
    protected HostResponse send(Consumer<EventSink> sender) throws InterruptedException, TimeoutException {
        var sink = new FormSink(client);
        sender.accept(sink);
        sink.kept.forEach(this::field);
        if (sink.code == null) {
            if (sink.kept.isEmpty()) {
                throw new IllegalStateException("The emitter sent no event");
            }
            return null; // a field kept for the next event: it goes with it
        }
        sink.form.forEach(this::field);
        return submit(sink.code);
    }

    /** The values of the current scope, or {@code null} if the server has not pushed it yet. */
    protected Map<String, Object> values() {
        var s = scope();
        return s != null ? s.values() : null;
    }

    /** The sink of one send: keeps the event the emitter gives it, for {@link #send} to submit. */
    private static final class FormSink implements EventSink {

        private final HostClient client;
        private Integer code;
        private Map<String, Object> form;
        private final Map<String, Object> kept = new java.util.HashMap<>();

        FormSink(HostClient client) {
            this.client = client;
        }

        @Override
        public void send(int code, Map<String, Object> form) {
            this.code = code;
            this.form = form;
        }

        /** The probe shows no busy state: it goes as any other. */
        @Override
        public void sendSilent(int code, Map<String, Object> form) {
            send(code, form);
        }

        @Override
        public void keep(Map<String, Object> form) {
            kept.putAll(form);
        }

        @Override
        public void state(String field, Object value) {
            // the probe reads the scope only as the host sends it
        }

        @Override
        public Object secret(String clearText) {
            return HostClient.secret(clearText);
        }

        @Override
        public List<Map<String, Object>> chooseFiles(List<?> files) {
            return client.chooseFiles(files);
        }
    }
}
