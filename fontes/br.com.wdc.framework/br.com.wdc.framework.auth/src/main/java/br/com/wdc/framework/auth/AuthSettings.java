package br.com.wdc.framework.auth;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

import org.jooq.DSLContext;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;

/**
 * What the sign-in and the sessions are made with ({@link AuthenticationServiceImpl}): the application's users, the
 * secret the tokens are signed with, the {@code DSLContext} of the module whose database holds the tables, and the
 * scheduler the expired rows are evicted on — the rest has a default.
 *
 * <pre>
 * var auth = new AuthenticationServiceImpl(new AuthSettings(new StoreAuthUsers(), jwtSecret, StoreDSLContext::current,
 *         scheduler)
 *         .withRefreshTokenTtl(Duration.ofDays(7))
 *         .withEvents(cluster.sessionEvents()));
 * cleanUp.push(auth::close);
 * </pre>
 */
public final class AuthSettings {

    private final AuthUsers users;
    private final String jwtSecret;
    private final Supplier<DSLContext> dsl;
    private final ScheduledExecutor scheduler;
    private AuthTables tables = AuthTables.DEFAULT;
    private Duration refreshTokenTtl = Duration.ofDays(7);
    private SessionEvents events = SessionEvents.NONE;
    private AuthMeters meters = AuthMeters.NONE;
    private LoginThrottle.Policy throttle = LoginThrottle.Policy.DEFAULT;

    /**
     * @param users     the application's users
     * @param jwtSecret what signs the access tokens, and derives the made-up parameters of an unknown user: refused
     *                  unless it follows {@link JwtSecretRule}
     * @param dsl       the {@code DSLContext} the tables are read and written with, the application's module's: inside
     *                  one of its transactions it shares the transaction's connection
     * @param scheduler what evicts, every hour, the expired sessions and challenges and the forgotten sign-in failures
     */
    public AuthSettings(AuthUsers users, String jwtSecret, Supplier<DSLContext> dsl, ScheduledExecutor scheduler) {
        this.jwtSecret = JwtSecretRule.require(jwtSecret);
        this.users = Objects.requireNonNull(users, "users");
        this.dsl = Objects.requireNonNull(dsl, "dsl");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler: the expired rows are evicted on it");
    }

    /** The names of the tables; {@link AuthTables#DEFAULT} unless set. */
    public AuthSettings withTables(AuthTables tables) {
        this.tables = Objects.requireNonNull(tables, "tables");
        return this;
    }

    /** How long a refresh token renews its session, counted from the end of its access token; 7 days unless set. */
    public AuthSettings withRefreshTokenTtl(Duration refreshTokenTtl) {
        this.refreshTokenTtl = Objects.requireNonNull(refreshTokenTtl, "refreshTokenTtl");
        return this;
    }

    /** How the other instances learn of the sessions that change here, and this one of theirs; none unless set. */
    public AuthSettings withEvents(SessionEvents events) {
        this.events = Objects.requireNonNull(events, "events");
        return this;
    }

    /** What counts the sign-ins and the renewals, for the host's metrics; nothing unless set. */
    public AuthSettings withMeters(AuthMeters meters) {
        this.meters = Objects.requireNonNull(meters, "meters");
        return this;
    }

    /** How failed sign-ins on one account wait; {@link LoginThrottle.Policy#DEFAULT} unless set. */
    public AuthSettings withThrottle(LoginThrottle.Policy throttle) {
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        return this;
    }

    public AuthUsers users() {
        return this.users;
    }

    public String jwtSecret() {
        return this.jwtSecret;
    }

    public Supplier<DSLContext> dsl() {
        return this.dsl;
    }

    public ScheduledExecutor scheduler() {
        return this.scheduler;
    }

    public AuthTables tables() {
        return this.tables;
    }

    public Duration refreshTokenTtl() {
        return this.refreshTokenTtl;
    }

    public SessionEvents events() {
        return this.events;
    }

    public AuthMeters meters() {
        return this.meters;
    }

    public LoginThrottle.Policy throttle() {
        return this.throttle;
    }
}
