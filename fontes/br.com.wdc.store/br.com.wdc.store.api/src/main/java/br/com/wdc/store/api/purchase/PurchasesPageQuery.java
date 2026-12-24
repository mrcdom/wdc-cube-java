package br.com.wdc.store.api.purchase;

import java.util.List;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;
import br.com.wdc.store.api.StoreApi;

/**
 * A page of the signed-in user's purchases, the most recent first.
 */
public final class PurchasesPageQuery implements ApiAction<PurchasesPageQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param page   the page of purchases
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(PurchasePage page, ApiTiming timing) {
    }

    private final Integer page;
    private final Integer pageSize;

    public PurchasesPageQuery() {
        this(null, null);
    }

    private PurchasesPageQuery(Integer page, Integer pageSize) {
        this.page = page;
        this.pageSize = pageSize;
    }

    /** The page, from 0. */
    public PurchasesPageQuery withPage(Integer page) {
        return new PurchasesPageQuery(page, pageSize);
    }

    /** How many purchases a page has. */
    public PurchasesPageQuery withPageSize(Integer pageSize) {
        return new PurchasesPageQuery(page, pageSize);
    }

    public Integer page() {
        return page;
    }

    public Integer pageSize() {
        return pageSize;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /purchases?page=0&pageSize=10}. */
    public static final class Contract extends ActionContract<PurchasesPageQuery, PurchasePage, Outcome> {

        private final ActionParam<Integer> page = query("page", ParamType.INT, "The page, from 0; 0 when absent")
                .atLeast(0);
        private final ActionParam<Integer> pageSize = query("pageSize", ParamType.INT,
                "How many purchases a page has, 1 to " + StoreApi.MAX_ROWS + "; 10 when absent").atLeast(1)
                .atMost(StoreApi.MAX_ROWS);

        private Contract() {
            super(HttpMethod.GET, "/purchases", "purchase",
                    "One page of the caller's purchases, from the most recent to the oldest",
                    ActionAnswer.of(PurchasePage.CODEC, PurchasePage.class));
        }

        @Override
        protected void write(ActionRequest request, PurchasesPageQuery action) {
            request.set(page, action.page());
            request.set(pageSize, action.pageSize());
        }

        @Override
        protected PurchasesPageQuery read(ActionRequest request) {
            return new PurchasesPageQuery()
                    .withPage(request.get(page))
                    .withPageSize(request.get(pageSize));
        }

        @Override
        protected Outcome outcome(ApiReply<PurchasePage> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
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
            @Schema(description = "How many purchases there are") Integer totalItems) {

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
                Codecs.INT.write(out, value.page);
                out.name("totalPages");
                Codecs.INT.write(out, value.totalPages);
                out.name("totalItems");
                Codecs.INT.write(out, value.totalItems);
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
                Integer totalItems = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "items" -> items = Codecs.listOf(PurchaseSummary.CODEC).read(in);
                        case "page" -> page = Codecs.INT.read(in);
                        case "totalPages" -> totalPages = Codecs.INT.read(in);
                        case "totalItems" -> totalItems = Codecs.INT.read(in);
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
     * @param purchasedAt when it was made, in milliseconds since the epoch (UTC)
     * @param total its total, in US dollars
     * @param productNames the names of its products
     */
    @Schema(description = "A purchase in the list of the signed-in user's purchases.")
    public record PurchaseSummary(
            @Schema(description = "The purchase") Long id,
            @Schema(description = "When it was made, in milliseconds since the epoch (UTC)") Long purchasedAt,
            @Schema(description = "Its total, in US dollars") Double total,
            @Schema(description = "The names of its products") List<String> productNames) {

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
                out.name("purchasedAt");
                Codecs.LONG.write(out, value.purchasedAt);
                out.name("total");
                Codecs.DOUBLE.write(out, value.total);
                out.name("productNames");
                Codecs.listOf(Codecs.STRING).write(out, value.productNames);
                out.endObject();
            }

            @Override
            public PurchaseSummary read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Long id = null;
                Long purchasedAt = null;
                Double total = null;
                List<String> productNames = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "id" -> id = Codecs.LONG.read(in);
                        case "purchasedAt" -> purchasedAt = Codecs.LONG.read(in);
                        case "total" -> total = Codecs.DOUBLE.read(in);
                        case "productNames" -> productNames = Codecs.listOf(Codecs.STRING).read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new PurchaseSummary(id, purchasedAt, total, productNames);
            }
        };

    }
}
