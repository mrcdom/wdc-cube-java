package br.com.wdc.store.api.purchase;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A page of the signed-in user's purchases, the most recent first.
 */
public class PurchasesPageQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<PurchasesPageQuery, Outcome>> RUN = new AtomicReference<>(
            PurchasesPageQuery::remote);

    /**
     * What it answers.
     *
     * @param page   the page of purchases
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(PurchasePage page, ApiTiming timing) {
    }

    @Schema(description = "The page, from 0", minimum = "0")
    private Integer page;

    @Schema(description = "How many purchases a page has", minimum = "1")
    private Integer pageSize;

    /** The page, from 0. */
    public PurchasesPageQuery withPage(Integer page) {
        this.page = page;
        return this;
    }

    /** How many purchases a page has. */
    public PurchasesPageQuery withPageSize(Integer pageSize) {
        this.pageSize = pageSize;
        return this;
    }

    public Integer page() {
        return page;
    }

    public Integer pageSize() {
        return pageSize;
    }

    @Operation(summary = "Lists the signed-in user's purchases")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(PurchasesPageQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/purchases")
                .query("page", action.page)
                .query("pageSize", action.pageSize)
                .call(session, PurchasePage.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

    /**
     * A page of the signed-in user's purchases, the most recent first.
     *
     * @param items the purchases of the page
     * @param page the page, from 0
     * @param totalPages how many pages there are
     * @param totalItems how many purchases there are
     */
    @Schema(description = "A page of the signed-in user's purchases, the most recent first.")
    public record PurchasePage(
            @Schema(description = "The purchases of the page") List<PurchaseSummary> items,
            @Schema(description = "The page, from 0") Integer page,
            @Schema(description = "How many pages there are") Integer totalPages,
            @Schema(description = "How many purchases there are") Long totalItems) {

        public static final JsonCodec<PurchasePage> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, PurchasePage value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("items");
                Codecs.listOf(PurchaseSummary.CODEC).write(out, value.items);
                out.name("page");
                Codecs.INTEGER.write(out, value.page);
                out.name("totalPages");
                Codecs.INTEGER.write(out, value.totalPages);
                out.name("totalItems");
                Codecs.LONG.write(out, value.totalItems);
                out.endObject();
            }

            @Override
            public PurchasePage read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                List<PurchaseSummary> items = null;
                Integer page = null;
                Integer totalPages = null;
                Long totalItems = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "items" -> items = Codecs.listOf(PurchaseSummary.CODEC).read(in);
                        case "page" -> page = Codecs.INTEGER.read(in);
                        case "totalPages" -> totalPages = Codecs.INTEGER.read(in);
                        case "totalItems" -> totalItems = Codecs.LONG.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new PurchasePage(items, page, totalPages, totalItems);
            }
        };

    }

    /**
     * A purchase in the list of the signed-in user's purchases.
     *
     * @param id the purchase
     * @param date when it was made, in milliseconds since the epoch
     * @param total its total, in US dollars
     * @param items the names of its products
     */
    @Schema(description = "A purchase in the list of the signed-in user's purchases.")
    public record PurchaseSummary(
            @Schema(description = "The purchase") Long id,
            @Schema(description = "When it was made, in milliseconds since the epoch") Long date,
            @Schema(description = "Its total, in US dollars") Double total,
            @Schema(description = "The names of its products") List<String> items) {

        public static final JsonCodec<PurchaseSummary> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, PurchaseSummary value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("id");
                Codecs.LONG.write(out, value.id);
                out.name("date");
                Codecs.LONG.write(out, value.date);
                out.name("total");
                Codecs.DOUBLE.write(out, value.total);
                out.name("items");
                Codecs.listOf(Codecs.STRING).write(out, value.items);
                out.endObject();
            }

            @Override
            public PurchaseSummary read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Long id = null;
                Long date = null;
                Double total = null;
                List<String> items = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "id" -> id = Codecs.LONG.read(in);
                        case "date" -> date = Codecs.LONG.read(in);
                        case "total" -> total = Codecs.DOUBLE.read(in);
                        case "items" -> items = Codecs.listOf(Codecs.STRING).read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new PurchaseSummary(id, date, total, items);
            }
        };

    }
}
