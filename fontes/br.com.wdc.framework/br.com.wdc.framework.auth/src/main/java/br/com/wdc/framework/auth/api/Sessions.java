package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.auth.AuthenticationServiceImpl;
import br.com.wdc.framework.domain.security.AuthResult;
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

    /** The user as the screens greet them, their roles sorted; {@code null} when there is no such user. */
    static SessionUser userOf(long userId) {
        var user = service().users()
                .byId(userId);
        return user == null ? null
                : new SessionUser(user.id(), user.name(), user.roles()
                        .stream()
                        .sorted()
                        .toList());
    }

    /** The answer for a session that started or was renewed; a user that is gone ends it at once. */
    static SignedIn signedIn(AuthResult result) {
        if (result == null) {
            throw new ApiException(SessionStructs.Error.INVALID_CREDENTIALS);
        }
        var user = userOf(result.userId());
        if (user == null) {
            service().logout(result.refreshToken(), result.persistentToken());
            throw new ApiException(SessionStructs.Error.INVALID_CREDENTIALS);
        }
        return new SignedIn(user, result.accessToken(), result.refreshToken(), String.valueOf(result.expiresAt()),
                result.serverSignature(), result.persistentToken());
    }

}
