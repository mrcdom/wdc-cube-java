package br.com.wdc.framework.cube.remote;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.PresenterBase;
import br.com.wdc.framework.cube.Scope;

/**
 * Contract for a remote-capable application instance.
 * <p>
 * Implemented by concrete application classes that extend their
 * project-specific {@code CubeApplication} subclass and delegate remote
 * infrastructure to {@link RemoteApplicationSupport}.
 * <p>
 * Most methods have default implementations that delegate to
 * {@link #getRemote()}. Implementors only need to provide
 * {@code getRemote()}, {@code getRootPresenter()},
 * and {@code release()}.
 */
public interface RemoteApplication {

    // :: Support accessor (single delegation point)

    RemoteApplicationSupport getRemote();

    // :: Identity

    default String getId() {
        return getRemote().getId();
    }

    // :: Life without a connection

    /**
     * Whether the session outlives its connection. Without it, a closed WebSocket leaves the application
     * {@link RemoteApplicationSupport#GRACE_AFTER_DROP} for its client to come back, and then the registry releases it;
     * with it, the application waits for the client to reconnect, until it expires. Typically: a signed-in user's
     * session. Whatever it answers, a registry that keeps no session without its connection
     * ({@link RemoteApplicationRegistry#isImmediateRelease}) releases it at once.
     */
    default boolean keepsSessionWithoutConnection() {
        return false;
    }
    
    default RemoteDataSecurity getDataSecurity() {
        return this.getRemote().getDataSecurity();
    }

    // :: WebSocket session

    default WebSocketConnection getWsSession() {
        return getRemote().getWsSession();
    }

    /** See {@link RemoteApplicationSupport#claimIfIdle}. */
    default boolean claimIfIdle() {
        return getRemote().claimIfIdle();
    }

    /** See {@link RemoteApplicationSupport#isReleased}. */
    default boolean isReleased() {
        return getRemote().isReleased();
    }


    /**
     * The client's address, for the log: the {@code X-Real-IP} a trusted proxy in front sets or, from anyone else, the
     * connection's own; {@code 127.0.0.1} while none is known.
     */
    default String getClientIp() {
        return getRemote().getClientIp();
    }

    // :: Lifecycle

    void release();

    default void extendLife() {
        getRemote().extendLife();
    }

    default boolean isExpired(long now) {
        return getRemote().isExpired(now);
    }

    /** See {@link RemoteApplicationSupport#waitsAfterDrop}. */
    default boolean waitsAfterDrop() {
        return getRemote().waitsAfterDrop();
    }

    default void resetForReconnect() {
        getRemote().resetForReconnect();
    }

    // :: View management

    default int nextInstanceId() {
        return getRemote().nextInstanceId();
    }

    /** The view that draws the scope for the client, made the first time a scope that holds it is written. */
    default RemoteViewImpl viewOf(Scope scope) {
        return getRemote().viewOf(scope);
    }

    default void forgetView(RemoteViewImpl view) {
        getRemote().forgetView(view);
    }

    default void putView(RemoteViewImpl view) {
        getRemote().putView(view);
    }

    default void removeView(String instanceId) {
        getRemote().removeView(instanceId);
    }

    default void markDirty(RemoteViewImpl view) {
        getRemote().markDirty(view);
    }

    default void updateAllViews() {
        getRemote().updateAllViews();
    }

    // :: Request processing

    default void sendResponse(Map<String, Object> request) throws Exception {
        getRemote().sendResponse(request);
    }

    /** See {@link RemoteApplicationSupport#sendCreationResponse}. */
    default void sendCreationResponse(Map<String, Object> request, boolean pageHadViews) {
        getRemote().sendCreationResponse(request, pageHadViews);
    }

    /** @return {@code false} when the session was busy and nothing was flushed: the registry tries it again later */
    default boolean flushDirtyViews() {
        return getRemote().flushDirtyViews();
    }

    // :: Error handling

    /**
     * Shows the client an unexpected error, whatever raised it: the application's code or the host (a client message it
     * could not handle). By default the host's alert ({@link RemoteApplicationSupport#alertUnexpectedError}), which the
     * client words in its user's language; an application overrides it to show the error its own way.
     */
    default void alertUnexpectedError(Log log, String msg, Throwable e) {
        getRemote().alertUnexpectedError(log, msg, e);
    }

    // :: Navigation (app-specific, no default)
    
    PresenterBase getRootPresenter();

    default void safeGo(String path) {
        getRemote().safeGo(path);
    }

    // :: Registry coordination

    default AtomicBoolean dirtyQueued() {
        return getRemote().dirtyQueued();
    }

    default long getLastWakeupNanos() {
        return getRemote().getLastWakeupNanos();
    }

    default void setLastWakeupNanos(long nanos) {
        getRemote().setLastWakeupNanos(nanos);
    }

    default boolean isProcessingSubmit() {
        return getRemote().isProcessingSubmit();
    }
}
