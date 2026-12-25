package br.com.wdc.store.view.remote.shell.swt;

import java.util.Map;

import br.com.wdc.framework.cube.Scope;

import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.swt.AbstractViewSwt;

/**
 * Context provided to remote view adapters, giving access to the remote scopes and event submission. Implemented by {@link StoreSwtRemoteApp}.
 */
interface RemoteViewContext {

	/** Returns the current {@link ScopeSnapshot} for the given vsid, or {@code null} if unavailable. */
	ScopeSnapshot scope(String vsid);

	/** Looks up a registered view by vsid, or {@code null} if not yet created. */
	AbstractViewSwt viewLookup(String vsid);

	/**
	 * Tells which view draws a scope rebuilt from what the host sent: the one the host referred to by vsid. Returns the
	 * scope, for a prop.
	 */
	<S extends Scope> S drawnBy(S scope, String vsid);

	/**
	 * Where the events of the view of the given vsid go: the generated senders of the view contract write to it.
	 */
	ViewContract.EventSink sink(String vsid);

	/** The address of a download a scope carries ({@code {"name", "type", "url"}}); {@code null} for none. */
	String downloadUrl(Map<String, Object> download);

}
