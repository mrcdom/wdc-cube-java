package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.framework.cube.ScopeError;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.remote.shell.swt.contract.br.com.wdc.framework.cube.ScopeErrorContract;
import br.com.wdc.store.view.remote.shell.swt.contract.br.com.wdc.store.i18n.MessageContract;

/** The messages of the host's scopes, from the structures the contract reads them as. */
final class WireMessages {

	private WireMessages() {
	}

	/** The message as the views show it (its nested messages alike); {@code null} for none. */
	static Message messageOf(MessageContract wire) {
		return wire != null ? Message.fromWire(wire.json()) : null;
	}

	/** The error as the views show it; {@code null} when there is none. */
	static ScopeError<Message> errorOf(ScopeErrorContract wire) {
		return wire != null ? new ScopeError<>(wire.code(), messageOf(wire.message())) : null;
	}
}
