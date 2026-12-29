package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.auth.AuthUser;
import br.com.wdc.framework.auth.AuthenticationServiceImpl;
import br.com.wdc.framework.domain.security.AuthenticationService;

/** What the session actions share: the authentication service, the user as the screens greet them, the answer. */
final class Sessions {

    private Sessions() {
        // prevent instantiation
    }

    /** The service the host installed ({@link AuthenticationService#BEAN}): this module's. */
    static AuthenticationServiceImpl service() {
        if (AuthenticationService.BEAN.get() instanceof AuthenticationServiceImpl service) {
            return service;
        }
        throw new IllegalStateException("No AuthenticationServiceImpl in AuthenticationService.BEAN");
    }

    /** The user as the screens greet them, read now; {@code null} when there is no such user. */
    static SessionUser userOf(long userId) {
        var user = service().users()
                .byId(userId);
        return user == null ? null : userOf(user);
    }

    /** The user as the screens greet them, their roles sorted. */
    static SessionUser userOf(AuthUser user) {
        return new SessionUser(user.id(), user.name(), user.roles()
                .stream()
                .sorted()
                .toList());
    }

    /**
     * The answer for a session that started or was renewed, greeting the user the service read last: a change of the
     * user committed since ends the session, so it is not read again.
     */
    static SignedIn signedIn(AuthenticationServiceImpl.Started started) {
        if (started == null) {
            throw new ApiException(SessionStructs.Error.INVALID_CREDENTIALS);
        }
        var result = started.result();
        return new SignedIn(userOf(started.user()), result.accessToken(), result.refreshToken(),
                String.valueOf(result.expiresAt()), result.serverSignature(), result.persistentToken());
    }

}
