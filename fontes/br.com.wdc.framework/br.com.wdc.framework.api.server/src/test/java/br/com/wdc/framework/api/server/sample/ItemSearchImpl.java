package br.com.wdc.framework.api.server.sample;

import java.util.Comparator;
import java.util.List;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.commons.lang.SortTerm;

/** Lists the items whose name has the text and that carry every tag, in the order of its terms. */
public final class ItemSearchImpl implements ApiCall<ItemSearch, List<Item>> {

    private final ItemShelf shelf;

    public ItemSearchImpl(ItemShelf shelf, ApiContext context) {
        this.shelf = shelf;
    }

    @Override
    public List<Item> run(ItemSearch action) {
        return this.shelf.items.values()
                .stream()
                .filter(i -> action.name() == null || i.name()
                        .contains(action.name()))
                .filter(i -> i.tags()
                        .containsAll(action.tag()))
                .sorted(orderOf(action.sort()))
                .limit(action.limit() == null ? Long.MAX_VALUE : action.limit())
                .toList();
    }

    private static Comparator<Item> orderOf(List<SortTerm<ItemSearch.ItemSort>> sort) {
        Comparator<Item> order = (a, b) -> 0;
        for (var term : sort) {
            Comparator<Item> byField = term.field() == ItemSearch.ItemSort.NAME ? Comparator.comparing(Item::name)
                    : Comparator.comparing(Item::id);
            order = order.thenComparing(term.descending() ? byField.reversed() : byField);
        }
        return order.thenComparing(Item::id);
    }
}
