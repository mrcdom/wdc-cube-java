package br.com.wdc.store.view.swt;

import java.util.Collection;

import br.com.wdc.framework.cube.PresenterBase;
import br.com.wdc.framework.cube.Scope;

/** Whether a scope is still in use by the presenters of the application. */
public final class LiveScopes {

    private LiveScopes() {
        // NOOP
    }

    /**
     * Whether the scope belongs to one of the presenters ({@link Scope#presenter}): it is the scope of one, or a segment
     * or row one holds. A released presenter is no longer among them.
     */
    public static boolean isLive(Scope scope, Collection<? extends PresenterBase> presenters) {
        if (scope == null || scope.presenter() == null) {
            return false;
        }
        for (var presenter : presenters) {
            if (presenter == scope.presenter()) {
                return true;
            }
        }
        return false;
    }
}
