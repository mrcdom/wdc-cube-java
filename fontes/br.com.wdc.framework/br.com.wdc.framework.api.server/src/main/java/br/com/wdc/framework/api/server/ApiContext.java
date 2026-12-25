package br.com.wdc.framework.api.server;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * The context of one call of an action, that the {@link ApiInvoker} builds for its implementation.
 *
 * @param user          the signed-in user, resolved by the server from the session's access token and never read from
 *                      the request; {@code null} for a public action called without a session
 * @param clientAddress the address of whoever called: over REST, the client's (behind a trusted proxy, the one it
 *                      tells); in the same process, the one the application gives its runner, {@code null}
 *                      for none
 * @param answerHeaders the headers the implementation puts in the answer ({@link #header})
 */
public record ApiContext(SecurityContext user, String clientAddress, Map<String, String> answerHeaders) {

    /** A context whose answer has no headers yet. */
    public ApiContext(SecurityContext user, String clientAddress) {
        this(user, clientAddress, new LinkedHashMap<>());
    }

    /**
     * Puts a header in the answer: something the action's {@code Outcome} reads apart from the body
     * ({@code reply.header(name)}). Over REST it goes as a header; in the same process it reaches the {@code Outcome}
     * as it is.
     */
    public void header(String name, String value) {
        answerHeaders.put(name, value);
    }

    /** The signed-in user; {@link Api.Error#SESSION_EXPIRED} when there is none. */
    public SecurityContext requireUser() {
        if (user == null) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        return user;
    }

    /**
     * The signed-in user, who must hold one of these roles: {@link Api.Error#SESSION_EXPIRED} when there is no user,
     * {@link Api.Error#FORBIDDEN} when the user holds none of them.
     */
    public SecurityContext requireRole(Collection<String> roles) {
        var signedIn = requireUser();
        var held = signedIn.roles();
        if (held == null || roles.stream().noneMatch(held::contains)) {
            throw new ApiException(Api.Error.FORBIDDEN);
        }
        return signedIn;
    }

}
