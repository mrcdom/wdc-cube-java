package br.com.wdc.framework.api.server;

import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * The context of one call of an action, that whoever runs the implementation — the dispatcher, or the binding in the
 * same process — builds for it.
 *
 * @param user          the signed-in user, resolved from the session's access token; {@code null} for a
 *                      {@link br.com.wdc.framework.api.Public} action called without a session
 * @param session       the session of the call, for the actions this one calls
 * @param clientAddress the address of whoever called over REST; {@code null} in the same process
 */
public record ApiContext(SecurityContext user, ApiSession session, String clientAddress) {

    /** The signed-in user; {@link br.com.wdc.framework.api.Api.Error#SESSION_EXPIRED} when there is none. */
    public SecurityContext requireUser() {
        if (user == null) {
            throw new br.com.wdc.framework.api.ApiException(br.com.wdc.framework.api.Api.Error.SESSION_EXPIRED);
        }
        return user;
    }

}
