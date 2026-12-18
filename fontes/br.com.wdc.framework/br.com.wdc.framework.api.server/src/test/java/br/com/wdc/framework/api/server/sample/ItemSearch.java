package br.com.wdc.framework.api.server.sample;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;

public class ItemSearch {

    public static final AtomicReference<ApiRun<ItemSearch, List<Item>>> RUN = new AtomicReference<>(
            ItemSearch::remote);

    private String name;
    private List<String> tag = List.of();
    private Integer limit;

    public ItemSearch withName(String name) {
        this.name = name;
        return this;
    }

    public ItemSearch withTag(List<String> tag) {
        this.tag = tag;
        return this;
    }

    public ItemSearch withLimit(Integer limit) {
        this.limit = limit;
        return this;
    }

    public String name() {
        return name;
    }

    public List<String> tag() {
        return tag;
    }

    public Integer limit() {
        return limit;
    }

    public List<Item> run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static List<Item> remote(ItemSearch action, ApiSession session) {
        return HttpCall.current().get("/items")
                .query("name", action.name)
                .query("tag", action.tag)
                .query("limit", action.limit)
                .call(session, Codecs.listOf(Item.CODEC));
    }

}
