package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Drops the bindings of the views the server let go of. The server says which it released ({@code releasedViews}, in
 * any message) and, once after a reconnection or in the answer that starts a session made again, which it still has
 * ({@code activeViews}). A view on screen when it is released is dropped as soon as it leaves the screen; one the
 * server sends again (a session made anew hands out the ids of the one before) is alive, whatever the server said
 * before.
 */
public class ViewGarbageCollector {

    private final ScopeCoordinator app;
    /** The views on screen now. */
    private final Set<String> mountedViews = new HashSet<>();
    /** The views the server let go of that were still on screen: dropped when they leave it. */
    private final Set<String> releasedByServer = new HashSet<>();

    public ViewGarbageCollector(ScopeCoordinator app) {
        this.app = app;
    }

    /** The view is on screen. */
    public void mount(String vsid) {
        mountedViews.add(vsid);
    }

    /** The view left the screen: dropped now if the server let go of it meanwhile. */
    public void unmount(String vsid) {
        mountedViews.remove(vsid);
        if (releasedByServer.remove(vsid)) {
            app.viewMap.remove(vsid);
        }
    }

    /**
     * The server let go of these views ({@code releasedViews}): each one is dropped now, or as soon as it leaves the
     * screen.
     */
    public void released(List<?> vsids) {
        for (Object item : vsids) {
            if (!(item instanceof String vsid)) {
                continue;
            }
            if (mountedViews.contains(vsid)) {
                releasedByServer.add(vsid);
            } else {
                app.viewMap.remove(vsid);
            }
        }
    }

    /**
     * The views the server still has ({@code activeViews}). A view it does not list was released while the socket was
     * down, its {@code releasedViews} lost with that socket, or belonged to the session before the one made again: it
     * is released now.
     */
    public void active(List<?> vsids) {
        Set<Object> alive = new HashSet<>(vsids);
        var gone = new ArrayList<String>();
        for (String vsid : app.viewMap.keySet()) {
            if (!ScopeCoordinator.BROWSER_VSID.equals(vsid) && !alive.contains(vsid)) {
                gone.add(vsid);
            }
        }
        released(gone);
    }

    /** The server sent this view: it is alive, whatever it said before. */
    public void sent(String vsid) {
        releasedByServer.remove(vsid);
    }
}
