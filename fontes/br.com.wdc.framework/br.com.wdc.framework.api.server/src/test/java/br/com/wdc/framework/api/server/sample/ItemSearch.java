package br.com.wdc.framework.api.server.sample;

import java.util.List;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.lang.SortTerm;

public final class ItemSearch implements ApiAction<ItemSearch.Outcome> {

    public static final Contract CONTRACT = new Contract();

    private final String name;
    private final List<String> tag;
    private final Integer limit;
    private final List<SortTerm<ItemSort>> sort;

    public ItemSearch() {
        this(null, List.of(), null, List.of());
    }

    private ItemSearch(String name, List<String> tag, Integer limit, List<SortTerm<ItemSort>> sort) {
        this.name = name;
        this.tag = tag == null ? List.of() : List.copyOf(tag);
        this.limit = limit;
        this.sort = sort == null ? List.of() : List.copyOf(sort);
    }

    public ItemSearch withName(String name) {
        return new ItemSearch(name, tag, limit, sort);
    }

    public String name() {
        return name;
    }

    public ItemSearch withTag(List<String> tag) {
        return new ItemSearch(name, tag, limit, sort);
    }

    public List<String> tag() {
        return tag;
    }

    public ItemSearch withLimit(Integer limit) {
        return new ItemSearch(name, tag, limit, sort);
    }

    public Integer limit() {
        return limit;
    }

    public ItemSearch withSort(List<SortTerm<ItemSort>> sort) {
        return new ItemSearch(name, tag, limit, sort);
    }

    public List<SortTerm<ItemSort>> sort() {
        return sort;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param items  the items found
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(List<Item> items, ApiTiming timing) {
    }

    /** What the items order by. */
    public enum ItemSort {
        NAME, ID
    }

    public static final class Contract extends ActionContract<ItemSearch, List<Item>, Outcome> {

        private final ActionParam<String> name = query("name", ParamType.STRING, "A part of the name");
        private final ActionParam<List<String>> tag = queryList("tag", ParamType.STRING, "The tags, all of them");
        private final ActionParam<Integer> limit = query("limit", ParamType.INT, "How many at most").atLeast(0);
        private final ActionParam<List<SortTerm<ItemSort>>> sort = sortList("sort", ItemSort.values(), 2, "The order");

        private Contract() {
            super(HttpMethod.GET, "/items", "item", "Finds items", ActionAnswer.listOf(Item.CODEC, Item.class));
        }

        @Override
        protected void write(ActionRequest request, ItemSearch action) {
            request.set(name, action.name());
            request.set(tag, action.tag());
            request.set(limit, action.limit());
            request.set(sort, action.sort());
        }

        @Override
        protected ItemSearch read(ActionRequest request) {
            return new ItemSearch()
                    .withName(request.get(name))
                    .withTag(request.get(tag))
                    .withLimit(request.get(limit))
                    .withSort(request.get(sort));
        }

        @Override
        protected Outcome outcome(ApiReply<List<Item>> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }
}
