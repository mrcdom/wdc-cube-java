package br.com.wdc.store.persistence.impl.repository;

import static br.com.wdc.store.persistence.impl.scheme.Sequences.SQ_USER;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnPersistentLogin.EN_PERSISTENT_LOGIN;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUser.EN_USER;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUserSession.EN_USER_SESSION;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.SortField;
import org.jooq.impl.DSL;

import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.framework.domain.repository.RowCap;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.api.security.PasswordVerifiers;
import br.com.wdc.framework.api.security.ScramVerifier;
import br.com.wdc.framework.auth.AuthUsers;
import br.com.wdc.framework.jooq.ChangedColumns;
import br.com.wdc.framework.jooq.CriterionTranslator;
import br.com.wdc.framework.jooq.JsonChildQueryBuilder;
import br.com.wdc.framework.jooq.JsonQuery;
import br.com.wdc.framework.jooq.JsonQueryBuilder;
import br.com.wdc.framework.domain.security.LoginKey;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserCriteria;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.scheme.tables.EnUser;
import br.com.wdc.store.persistence.impl.util.BaseRepositoryImpl;

public class UserRepositoryImpl extends BaseRepositoryImpl  implements UserRepository {
    
    // @formatter:off
    public static final JsonQuery<User, EnUser> QUERY = new JsonQueryBuilder<User, EnUser>()
            .setAlias("u")
            .setBeanFactory(User::new)
            .setTableFactory(EN_USER::as)
            .setDSLContextSupplier(UserRepositoryImpl::dsl)
            .setOrdering(UserRepositoryImpl::orderingOf)
            .addI64("id", u -> u.id(), (u, v) -> u.withId(v), t -> t.ID)
            .addStr("userName", u -> u.userName(), (u, v) -> u.withUserName(v), t -> t.USERNAME)
            .addStr("password", u -> u.password(), (u, v) -> u.withPassword(v), t -> t.PASSWORD)
            .addStr("name", u -> u.name(), (u, v) -> u.withName(v), t -> t.NAME)
            .addStr("roles", u -> u.roles(), (u, v) -> u.withRoles(v), t -> t.ROLES)
            .build();
    // @formatter:on

    /**
     * Translates the requested ordering into {@code ORDER BY}, against the given table.
     *
     * <p>
     * This is where a provisioned ordering becomes columns: the criteria name the effect, and the choice of columns — and
     * of the tie-breaker — lives in the repository, which is what knows the schema. Every ordering by a non-unique field
     * breaks ties by the key; without that, two runs of the same query could return the rows in different orders.
     * </p>
     *
     * <p>
     * Takes {@code Object} because it is also called from another repository's child collection, where the criteria may
     * not be of this type — in that case, as with no order asked for, by key.
     * </p>
     */
    public static List<SortField<?>> orderingOf(EnUser t, Object criteriaObj) {
        if (!(criteriaObj instanceof UserCriteria criteria) || criteria.orderBy() == null) {
            return List.of(t.ID.asc()); // none asked for: by key — a slice of rows in no order is no page
        }
        return switch (criteria.orderBy()) {
        case OLDEST_FIRST -> List.of(t.ID.asc());
        case NEWEST_FIRST -> List.of(t.ID.desc());
        case NAME_A_TO_Z -> List.of(t.NAME.asc(), t.ID.asc());
        case LOGIN_A_TO_Z -> List.of(t.USERNAME.asc(), t.ID.asc());
        };
    }

    // :: Query helpers

    public static Condition applyConditions(JsonChildQueryBuilder<?, EnUser> cq) {
        if (cq.getCriteria() instanceof UserCriteria criteria) {
            return new ApplyConditions(cq.getChildTable()).apply(criteria);
        }
        return DSL.noCondition();
    }

    private static Condition applyConditions(EnUser t, UserCriteria criteria) {
        return new ApplyConditions(t).apply(criteria);
    }

    // :: UserRepository implementation

    @Override
    public boolean insert(User user) {
        requireVerifier(user.password());
        requireLoginThatSignsIn(user.userName());
        var dsl = dsl();

        if (user.id() == null) {
            user.withId(dsl.nextval(SQ_USER));
        }

        var step = dsl.insertInto(EN_USER)
                .set(EN_USER.ID, user.id());

        if (user.userName() != null) {
            step.set(EN_USER.USERNAME, user.userName());
            step.set(EN_USER.USERNAME_KEY, LoginKey.of(user.userName()));
        }
        if (user.password() != null) {
            step.set(EN_USER.PASSWORD, user.password());
        }
        if (user.name() != null) {
            step.set(EN_USER.NAME, user.name());
        }
        if (user.roles() != null) {
            step.set(EN_USER.ROLES, user.roles());
        }

        return step.execute() > 0;
    }

    /**
     * What a user's sessions stand on — the login, the roles and the password's verifier — as one digest (SHA-256,
     * Base64): it changes when any of them does, and a password written again gets a new salt, so even the same password
     * changes it. It never leaves the server.
     */
    public static String sessionStampOf(String userName, String roles, String verifier) {
        return AuthUsers.stamp(userName, roles, verifier);
    }

    /** The {@link #sessionStampOf(String, String, String) stamp} of the user as stored now; {@code null} when absent. */
    public static String sessionStampOf(long userId) {
        var row = dsl().select(EN_USER.USERNAME, EN_USER.ROLES, EN_USER.PASSWORD)
                .from(EN_USER)
                .where(EN_USER.ID.eq(userId))
                .fetchOne();
        return row == null ? null : sessionStampOf(row.value1(), row.value2(), row.value3());
    }

    /**
     * A login longer than {@value LoginKey#MAX_LENGTH} characters, or whose key ({@link LoginKey#of}, which a few letters make
     * longer than the login) is, is refused where it would be written.
     */
    private static void requireLoginThatSignsIn(String userName) {
        if (userName != null
                && (userName.length() > LoginKey.MAX_LENGTH || LoginKey.of(userName).length() > LoginKey.MAX_LENGTH)) {
            throw new InvalidRequestException("The login is longer than " + LoginKey.MAX_LENGTH + " characters");
        }
    }

    /** The columns a login is written in: the login as it is typed, and its key, which a sign-in finds it by. */
    private static Map<Field<?>, Object> loginColumns(String userName) {
        requireLoginThatSignsIn(userName);
        var columns = new LinkedHashMap<Field<?>, Object>();
        columns.put(EN_USER.USERNAME, userName);
        columns.put(EN_USER.USERNAME_KEY, userName == null ? null : LoginKey.of(userName));
        return columns;
    }

    /**
     * {@code EN_USER.PASSWORD} holds verifiers ({@link PasswordVerifiers}), never a password: whoever writes one here
     * has already turned the password into its verifier (the REST API does it for its clients).
     */
    private static String requireVerifier(String password) {
        if (password != null && ScramVerifier.parse(password) == null) {
            throw new InvalidRequestException("The password is stored as its SCRAM verifier, never as it is typed");
        }
        return password;
    }

    @Override
    public boolean update(User newBean, User oldBean, User projection) {
        if (newBean == null) {
            throw new InvalidRequestException("update of User without the new state");
        }

        if (newBean.id() == null) {
            throw new InvalidRequestException("update of User without the key (id)");
        }

        if (projection == null) {
            // the password too: a read's default leaves it out, but an update that carries one means to write it
            projection = this.newProjection()
                    .withPassword(ProjectionValues.INSTANCE.str);
            if (oldBean == null) {
                oldBean = new User(); // neither a projection nor the old state: the fields with a value
            }
        }

        var columns = ChangedColumns.of(dsl(), EN_USER, newBean, oldBean, projection);
        var loginChanged = columns.setAll(User::userName, UserRepositoryImpl::loginColumns);
        // The column is required: a password without a value is never written, whatever the old state says. One read
        // here carries the verifier, one read through the API never does — the same update means the same in both.
        var passwordChanged = columns.setIf(User::password, Objects::nonNull, EN_USER.PASSWORD,
                UserRepositoryImpl::requireVerifier);
        columns.set(User::name, EN_USER.NAME);
        var rolesChanged = columns.set(User::roles, EN_USER.ROLES);

        var updated = columns.execute(EN_USER.ID.eq(newBean.id()));
        // what the user's sessions were made from: the login, the password they were opened with, the roles they
        // decide with
        if (updated && (loginChanged || passwordChanged || rolesChanged)) {
            // they end, and a new sign-in carries what the user is now
            endSessionsOf(newBean.id());
        }
        return updated;
    }

    /** Ends the user's sessions, once the change that ends them commits ({@link AuthenticationService#endSessionsOf}). */
    private static void endSessionsOf(Long userId) {
        var auth = AuthenticationService.BEAN.get();
        if (auth != null) {
            auth.endSessionsOf(userId);
        }
    }

    @Override
    public int delete(UserCriteria criteria) {
        requireFilter("User", criteria);

        var dsl = dsl();
        var condition = applyConditions(EN_USER, criteria);
        var users = DSL.select(EN_USER.ID)
                .from(EN_USER)
                .where(condition);
        // what refers to the user goes before it: its sessions are ended first, as on a change (the copies held in
        // memory and the remote views signed in as the user too, not only the rows), then whatever rows are left of
        // them and of its persistent sign-ins
        dsl.fetch(users)
                .getValues(EN_USER.ID)
                .forEach(UserRepositoryImpl::endSessionsOf);
        dsl.deleteFrom(EN_USER_SESSION)
                .where(EN_USER_SESSION.USERID.in(users))
                .execute();
        dsl.deleteFrom(EN_PERSISTENT_LOGIN)
                .where(EN_PERSISTENT_LOGIN.USERID.in(users))
                .execute();
        return dsl.deleteFrom(EN_USER)
                .where(condition)
                .execute();
    }

    @Override
    public int count(UserCriteria criteria) {
        var dsl = dsl();
        return dsl.selectCount()
                .from(EN_USER)
                .where(applyConditions(EN_USER, criteria))
                .fetchOne()
                .value1();
    }

    @Override
    public List<User> fetch(UserCriteria criteria, int offset, int limit) {
        var queryLimit = RowCap.queryLimit(offset, limit);
        var prjBean = projectionFrom(criteria);

        return RowCap.fetched(limit, QUERY.fetchToList(prjBean, (t, q) -> {
            var cond = applyConditions(t, criteria);
            var step = q.where(cond);

            step.orderBy(orderingOf(t, criteria));

            step.limit(queryLimit);
            if (offset > 0) {
                step.offset(offset);
            }
        }));
    }


    // :: Internal

    private User projectionFrom(UserCriteria criteria) {
        if (criteria != null && criteria.projection() != null) {
            var prj = criteria.projection();
            if (prj.id() == null) {
                prj.withId(0L);
            }
            return prj;
        }
        return this.newProjection();
    }

    static class ApplyConditions {

        EnUser enUser;

        ApplyConditions(EnUser t) {
            this.enUser = t;
        }

        /**
         * The conditions for the fields that are set.
         *
         * <p>
         * Walking the fields and assembling the {@code AND} live in {@link CriterionTranslator}; here is only what is
         * specific to the entity — the column of each field and, for the password, the value conversion. Empty criteria
         * result in {@code noCondition()}, not in a false condition.
         * </p>
         */
        public Condition apply(UserCriteria criteria) {
            if (criteria == null) {
                return DSL.noCondition();
            }
            return CriterionTranslator.and(Arrays.asList(
                    CriterionTranslator.translate(enUser.ID, criteria.userId()),
                    CriterionTranslator.translate(enUser.USERNAME, criteria.userName()),
                    CriterionTranslator.translate(enUser.NAME, criteria.name()),
                    CriterionTranslator.translate(enUser.ROLES, criteria.roles()),
                    CriterionTranslator.anyOf(criteria.anyOf(), this::apply)));
        }
    }
}
