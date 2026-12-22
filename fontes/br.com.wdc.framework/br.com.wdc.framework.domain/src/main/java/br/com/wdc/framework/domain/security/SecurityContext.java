package br.com.wdc.framework.domain.security;

import java.util.Set;

/**
 * The signed-in user of a session: who they are and the roles they hold. The server resolves it from the session's
 * access token, for each call of an action, and hands it to the action's implementation.
 */
public interface SecurityContext {

	Long userId();

	String userName();

	/** The names of the user's roles — what a {@code DataPolicy} grants by. */
	Set<String> roles();

}
