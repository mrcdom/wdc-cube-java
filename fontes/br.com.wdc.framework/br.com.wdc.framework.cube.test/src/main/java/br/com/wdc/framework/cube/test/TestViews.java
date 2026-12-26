package br.com.wdc.framework.cube.test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

import br.com.wdc.framework.cube.Scope;

/**
 * What draws each scope in a test: a factory per scope class, and the view made for each scope the first time a test
 * asks for it ({@link #viewOf}). Weak on the scope: a scope that went away takes its view with it.
 *
 * <pre>
 * var views = new TestViews&lt;PetShopViewMock&gt;()
 *         .register(LoginScope.class, LoginViewMock::new)
 *         .register(ShellScope.class, ShellViewMock::new);
 * var login = (LoginViewMock) views.viewOf(rootScope.content.get());
 * </pre>
 *
 * @param <V> what the test's views have in common
 */
public final class TestViews<V> {

    private final Map<Class<?>, Function<Scope, ? extends V>> factories = new HashMap<>();
    private final Map<Scope, V> views = Collections.synchronizedMap(new WeakHashMap<>());

    /** The views of the scopes of {@code type} are made by {@code factory}. */
    @SuppressWarnings("unchecked")
    public <S extends Scope> TestViews<V> register(Class<S> type, Function<? super S, ? extends V> factory) {
        this.factories.put(type, scope -> factory.apply((S) scope));
        return this;
    }

    /**
     * The view of {@code scope}, made the first time; {@code null} for no scope.
     *
     * @throws IllegalStateException when no factory is registered for its class
     */
    public V viewOf(Scope scope) {
        if (scope == null) {
            return null;
        }
        return this.views.computeIfAbsent(scope, s -> {
            var factory = this.factories.get(s.getClass());
            if (factory == null) {
                throw new IllegalStateException("No view registered for scope " + s.getClass()
                        .getName());
            }
            return factory.apply(s);
        });
    }

    /** The view of {@code scope}, as {@code type}. */
    public <T extends V> T viewOf(Scope scope, Class<T> type) {
        var view = this.viewOf(scope);
        if (!type.isInstance(view)) {
            throw new AssertionError("Expected a " + type.getSimpleName() + " for " + scope + ", but " + view);
        }
        return type.cast(view);
    }
}
