package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.framework.cube.ScopeError;
import br.com.wdc.store.i18n.Message;

/** The messages of the host's scopes, from the structures the contract reads them as. */
final class WireMessages {

	private WireMessages() {
	}

	/** The message as the views show it (its nested messages alike); {@code null} for none. */
	static Message messageOf(StoreViewContract.Structs.Message wire) {
		return wire != null ? Message.fromWire(wire.json()) : null;
	}

	/** The error as the views show it; {@code null} when there is none. */
	static ScopeError<Message> errorOf(StoreViewContract.Structs.ScopeError wire) {
		return wire != null ? new ScopeError<>(wire.code(), messageOf(wire.message())) : null;
	}
}
