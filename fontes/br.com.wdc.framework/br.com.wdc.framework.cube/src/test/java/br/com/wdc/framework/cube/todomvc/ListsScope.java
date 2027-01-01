package br.com.wdc.framework.cube.todomvc;

import java.util.List;

import br.com.wdc.framework.cube.ActionOf;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

public final class ListsScope extends Scope {

    /** The names of the user's lists, as {@code id:name}. */
    public final Prop<List<String>> lists = prop("lists", List.of());

    public final Prop<Scope> content = prop("content");

    public ActionOf<String> onOpenList;
}
