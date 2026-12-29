package br.com.wdc.store.domain.user;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.domain.repository.Repository;

public interface UserRepository extends Repository<User, UserCriteria, Long> {

    AtomicReference<UserRepository> BEAN = new AtomicReference<>();
    
    /**
     * What a read brings when the criteria does not say: the user's own fields but the password, whose verifier is
     * asked for only by who checks it.
     */
    @Override
    default User newProjection() {
        return new User()
                .withId(PV.i64)
                .withUserName(PV.str)
                .withName(PV.str)
                .withRoles(PV.str);
    }

    /**
     * Lookup by key: a {@code UserCriteria} with equality on the primary key, resolved by {@code fetch}.
     *
     * @param projection {@code null} projects {@link #newProjection()} — the entity's shallow fields but the password.
     * @return the entity, or {@code null} if there is no row with that key.
     */
    @Override
    default User fetchById(Long userId, User projection) {
        if (userId == null) {
            return null;
        }

        var found = fetch(new UserCriteria()
                .withUserId(userId)
                .withProjection(projection != null ? projection : newProjection()), 0, 1);

        return found.isEmpty() ? null : found.get(0);
    }

}
