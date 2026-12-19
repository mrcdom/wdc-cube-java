package br.com.wdc.framework.api.server;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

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
 * @param answerHeaders the headers the implementation puts in the answer ({@link #header})
 */
public record ApiContext(SecurityContext user, ApiSession session, String clientAddress,
        Map<String, String> answerHeaders) {

    /** A context whose answer has no headers yet. */
    public ApiContext(SecurityContext user, ApiSession session, String clientAddress) {
        this(user, session, clientAddress, new LinkedHashMap<>());
    }

    /**
     * Puts a header in the answer: something the action's {@code Outcome} reads apart from the body
     * ({@code reply.header(name)}). Over REST it goes as a header; in the same process it reaches the {@code Outcome}
     * as it is.
     */
    public void header(String name, String value) {
        answerHeaders.put(name, value);
    }

    /** The signed-in user; {@link br.com.wdc.framework.api.Api.Error#SESSION_EXPIRED} when there is none. */
    public SecurityContext requireUser() {
        if (user == null) {
            throw new br.com.wdc.framework.api.ApiException(br.com.wdc.framework.api.Api.Error.SESSION_EXPIRED);
        }
        return user;
    }

    /**
     * The signed-in user, who must hold one of these roles: {@link br.com.wdc.framework.api.Api.Error#SESSION_EXPIRED}
     * when there is no user, {@link br.com.wdc.framework.api.Api.Error#FORBIDDEN} when the user holds none of them.
     */
    public SecurityContext requireRole(Collection<String> roles) {
        var signedIn = requireUser();
        var held = signedIn.roles();
        if (held == null || roles.stream().noneMatch(held::contains)) {
            throw new br.com.wdc.framework.api.ApiException(br.com.wdc.framework.api.Api.Error.FORBIDDEN);
        }
        return signedIn;
    }

}
