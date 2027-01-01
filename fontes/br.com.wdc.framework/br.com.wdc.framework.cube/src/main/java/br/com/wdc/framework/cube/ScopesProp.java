package br.com.wdc.framework.cube;

import java.util.List;

/**
 * An observed list of scopes ({@link Scope#scopes(String)}): the rows of a list, each one a view of its own. Its rows belong
 * to the scope's application, and a remote client gets it as {@code "<name>ViewIds"}, empty included. Replace the list
 * to change it: the presenter reuses the rows that stay, by identity, and a row that leaves the list leaves the screen.
 * A plain prop ({@link Scope#prop}, {@link Scope#keptProp}) refuses a list of scopes: only this one holds them.
 */
public final class ScopesProp<S extends Scope> extends Prop<List<S>> {

    ScopesProp(Scope owner, String name) {
        super(owner, name, List.of(), false, false, true, false);
    }

    /** Replaces the rows; {@code null} is no rows. */
    @Override
    public void set(List<S> rows) {
        super.set(rows != null ? rows : List.of());
    }
}
