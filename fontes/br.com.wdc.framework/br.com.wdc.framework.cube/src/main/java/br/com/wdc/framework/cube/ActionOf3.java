package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.log.Log;

/** An action the view fires with three values. See {@link Action}. */
@FunctionalInterface
public interface ActionOf3<T, U, V> {

    /** An action declared and not bound, like {@link Action#NOOP}. */
    static <T, U, V> ActionOf3<T, U, V> noop() {
        return (first, second, third) -> Log.getLogger(ActionOf3.class)
                .debug("Action not bound: {}, {}, {}", first, second, third);
    }

    void run(T first, U second, V third);
}
