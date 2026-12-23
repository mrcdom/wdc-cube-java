package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.domain.security.AuthResult;
import br.com.wdc.store.api.session.SessionStructs;
import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import br.com.wdc.store.domain.security.Role;
import br.com.wdc.store.api.session.SessionStructs.SignedIn;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserCriteria;
import br.com.wdc.store.domain.user.UserRepository;

/** What the session actions share: the authentication service, the user as the screens greet them, the answer. */
final class Sessions {

    private Sessions() {
        // prevent instantiation
    }

    static AuthenticationService service() {
        var service = AuthenticationService.BEAN.get();
        if (service == null) {
            throw new IllegalStateException("No AuthenticationService");
        }
        return service;
    }

    /** The user; {@code null} when there is no such user. */
    static SessionUser userOf(Long userId) {
        var pv = ProjectionValues.INSTANCE;
        var users = UserRepository.BEAN.get()
                .fetch(new UserCriteria()
                        .withUserId(userId)
                        .withProjection(new User()
                                .withId(pv.i64)
                                .withName(pv.str)
                                .withRoles(pv.str)), 0, 1);
        if (users.isEmpty()) {
            return null;
        }
        var user = users.get(0);
        return new SessionUser(user.id(), user.name(), Role.names(Role.parse(user.roles())).stream()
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
