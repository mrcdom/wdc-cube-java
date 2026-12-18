package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.framework.cube.ScopeError;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;
import br.com.wdc.store.i18n.Message;

/** The messages of the host's scopes: each travels as {@code {"key": ..., "args": {...}}}. */
final class WireMessages {

	private WireMessages() {
	}

	/** The message in {@code field} of {@code snapshot}; {@code null} when there is none. */
	static Message messageOf(ScopeSnapshot snapshot, String field) {
		return messageOf(snapshot.values().get(field));
	}

	/** The error in {@code field} of {@code snapshot} ({@code {"code", "message"}}); {@code null} when there is none. */
	static ScopeError<Message> errorOf(ScopeSnapshot snapshot, String field) {
		return ScopeError.fromWire(snapshot.values().get(field), WireMessages::messageOf);
	}

	/** The message of a wire value ({@code {"key", "args"}}, its nested messages alike); {@code null} when it is not one. */
	static Message messageOf(Object wire) {
		return Message.fromWire(wire);
	}
}
