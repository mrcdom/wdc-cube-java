package br.com.wdc.framework.cube;

public interface CubePresenter extends PresenterBase {

    boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest);

    /** Puts in {@code intent} what this presenter shows that the address carries; nothing by default. */
    default void publishParameters(CubeIntent intent) {
        // nothing to publish
    }

}
