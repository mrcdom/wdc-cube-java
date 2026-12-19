package br.com.wdc.cube.backend.supports;

import java.sql.Connection;

import br.com.wdc.framework.commons.log.Log;
import io.agroal.api.AgroalDataSourceListener;

/**
 * Puts what the pool notices into the log: Agroal logs nothing by itself, and a connection nobody gives back would go
 * unseen until the pool runs out. It only tells: the connection stays borrowed until whoever holds it closes it.
 */
final class PoolLogListener implements AgroalDataSourceListener {

    private static final Log LOG = Log.getLogger(PoolLogListener.class);

    @Override
    public void onConnectionLeak(Connection connection, Thread thread) {
        LOG.warn("A connection was not given back to the pool in time, possibly leaked; borrowed by {}", thread);
    }

    @Override
    public void onWarning(String message) {
        LOG.warn("Connection pool: {}", message);
    }

    @Override
    public void onWarning(Throwable warning) {
        LOG.warn("Connection pool: {}", String.valueOf(warning));
    }
}
