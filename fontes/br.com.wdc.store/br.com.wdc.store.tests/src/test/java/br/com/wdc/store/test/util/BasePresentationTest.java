package br.com.wdc.store.test.util;

import br.com.wdc.store.test.mock.StoreApplicationMock;

@SuppressWarnings("java:S2187") // base class — tests are in subclasses
public class BasePresentationTest extends BaseBusinessTest {

    /** What the test puts around the actions of {@link #app}. */
    protected final ActionIntercepts intercepts = new ActionIntercepts();

    protected StoreApplicationMock app;

    @Override
    public void before() {
        super.before();
        this.app = new StoreApplicationMock(this.intercepts.overTheEnvironment());
    }

    @Override
    public void after() {
        this.app.release();
    }

}
