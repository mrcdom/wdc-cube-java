package br.com.wdc.store.presentation.presenter.restricted.home;

import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.restricted.RestrictedKeys;

/**
 * The keys of the home and of the places inside it. See {@link RootKeys}.
 */
public class HomeKeys extends RestrictedKeys {

    public static final String PREFIX = "hm";

    public static final CubePlace PLACE = RestrictedKeys.PLACE.child("home", HomePresenter::new);

    /**
     * The last page an address may ask for. An address is user input: far beyond any statement, and small enough for
     * page times page size to stay an {@code int}. A page past the end shows the last one that exists.
     */
    public static final int MAX_PURCHASES_PAGE = 1_000_000;

    private static final class P {
        /** The page of the purchases panel (0 is the first). */
        static final String PURCHASES_PAGE = PREFIX + "-page";
    }

    public HomeKeys(StoreApplication app) {
        this(app, null);
    }

    public HomeKeys(StoreApplication app, CubeIntent intent) {
        super(app, intent, PLACE);
    }

    protected HomeKeys(StoreApplication app, CubeIntent intent, CubePlace place) {
        super(app, intent, place);
    }

    /** The page of the purchases panel: 0 to {@link #MAX_PURCHASES_PAGE}; 0 when the address carries none it can use. */
    public int purchasesPage() {
        var page = intent().getParameterAsInteger(P.PURCHASES_PAGE, null);
        return page != null && page > 0 ? Math.min(page, MAX_PURCHASES_PAGE) : 0;
    }

    /** The first page (the default) leaves the address. */
    public HomeKeys withPurchasesPage(int page) {
        intent().setParameter(P.PURCHASES_PAGE, page > 0 ? Integer.valueOf(Math.min(page, MAX_PURCHASES_PAGE)) : null);
        return this;
    }
}
