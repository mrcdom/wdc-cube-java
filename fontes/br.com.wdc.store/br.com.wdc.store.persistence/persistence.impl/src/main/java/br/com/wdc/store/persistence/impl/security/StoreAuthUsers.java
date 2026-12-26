package br.com.wdc.store.persistence.impl.security;

import static br.com.wdc.store.persistence.impl.scheme.tables.EnUser.EN_USER;

import org.jooq.Condition;

import br.com.wdc.framework.auth.AuthUser;
import br.com.wdc.framework.auth.AuthUsers;
import br.com.wdc.framework.domain.security.LoginKey;
import br.com.wdc.store.domain.security.Role;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.repository.UserRepositoryImpl;

/**
 * The store's users, as sign-in and sessions take them ({@code EN_USER}): the login, the name, the verifier, the roles
 * the store knows, and the stamp of what the sessions stand on ({@link UserRepositoryImpl#sessionStampOf}).
 */
public final class StoreAuthUsers implements AuthUsers {

    @Override
    public AuthUser byLogin(String login) {
        return login == null ? null : find(EN_USER.USERNAME_KEY.eq(LoginKey.of(login)));
    }

    @Override
    public AuthUser byId(long userId) {
        return find(EN_USER.ID.eq(userId));
    }

    private static AuthUser find(Condition which) {
        var row = StoreDSLContext.current()
                .select(EN_USER.ID, EN_USER.USERNAME, EN_USER.NAME, EN_USER.PASSWORD, EN_USER.ROLES)
                .from(EN_USER)
                .where(which)
                .fetchOne();
        if (row == null) {
            return null;
        }
        var roles = Role.names(Role.parse(row.value5()))
                .stream()
                .sorted()
                .toList();
        return new AuthUser(row.value1(), row.value2(), row.value3(), row.value4(), roles,
                UserRepositoryImpl.sessionStampOf(row.value2(), row.value5(), row.value4()));
    }
}
