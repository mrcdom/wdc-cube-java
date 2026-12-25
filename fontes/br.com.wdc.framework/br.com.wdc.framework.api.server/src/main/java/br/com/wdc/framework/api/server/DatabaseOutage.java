package br.com.wdc.framework.api.server;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import br.com.wdc.framework.domain.exception.OfflineException;

/**
 * Whether a failure is the data out of reach, rather than a mistake: an {@link OfflineException}, or, anywhere in its
 * causes (and along the chain of an {@link SQLException}, {@link SQLException#getNextException()}), a connection the
 * database refused, lost or could not give — a JDBC connection failure ({@link SQLTransientConnectionException},
 * which a pool that ran out of time waiting for one throws, and {@link SQLNonTransientConnectionException}), an SQL
 * state of class {@code 08} but for PostgreSQL's {@code 08P01} (a protocol violation, which a client's mistake can
 * cause), or a server that shut down or restarts under the query ({@code 57P01} to {@code 57P03}). A caller is told
 * {@link br.com.wdc.framework.api.Api.Error#UNAVAILABLE}, and may try again; anything else stays the server's mistake.
 * <p>
 * A socket refused outside a driver (a call to another service) is not the database: it stays the server's mistake.
 */
public final class DatabaseOutage {

    private static final Set<String> SHUTDOWN_STATES = Set.of("57P01", "57P02", "57P03");

    private DatabaseOutage() {
        // prevent instantiation
    }

    /** Whether {@code failure} is the database out of reach. */
    public static boolean isOutage(Throwable failure) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        var pending = new ArrayDeque<Throwable>();
        pending.add(failure);
        while (!pending.isEmpty()) {
            var current = pending.removeFirst();
            if (!seen.add(current)) {
                continue;
            }
            if (current instanceof OfflineException || current instanceof SQLTransientConnectionException
                    || current instanceof SQLNonTransientConnectionException) {
                return true;
            }
            if (current instanceof SQLException sql) {
                if (isOutageState(sql.getSQLState())) {
                    return true;
                }
                if (sql.getNextException() != null) {
                    pending.add(sql.getNextException());
                }
            }
            if (current.getCause() != null) {
                pending.add(current.getCause());
            }
        }
        return false;
    }

    private static boolean isOutageState(String state) {
        return state != null && (state.startsWith("08") && !state.equals("08P01") || SHUTDOWN_STATES.contains(state));
    }

}
