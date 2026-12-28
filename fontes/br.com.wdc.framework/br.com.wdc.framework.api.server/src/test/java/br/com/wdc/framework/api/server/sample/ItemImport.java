package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;

/** Imports a number of rows, reporting each one done: an action that reports how far it got. */
public final class ItemImport implements ApiAction.Reporting<ItemImport.Outcome, ItemImport.Done> {

    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param imported how many rows it imported
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Long imported, ApiTiming timing) {
    }

    /**
     * How far it got.
     *
     * @param rows  the rows done
     * @param total the rows in all
     */
    public record Done(int rows, int total) {

        public static final JsonCodec<Done> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, Done value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("rows");
                Codecs.INT.write(out, value.rows);
                out.name("total");
                Codecs.INT.write(out, value.total);
                out.endObject();
            }

            @Override
            public Done read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                int rows = 0;
                int total = 0;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "rows" -> rows = Codecs.INT.read(in);
                        case "total" -> total = Codecs.INT.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new Done(rows, total);
            }
        };
    }

    private final Integer rows;

    public ItemImport() {
        this(null);
    }

    private ItemImport(Integer rows) {
        this.rows = rows;
    }

    public ItemImport withRows(Integer rows) {
        return new ItemImport(rows);
    }

    public Integer rows() {
        return rows;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<ItemImport, Long, Outcome> {

        private final ActionParam<Integer> rows = query("rows", ParamType.INT, "How many rows");

        private Contract() {
            super(HttpMethod.POST, "/items/import", "item", "Imports rows", ActionAnswer.of(Codecs.LONG, Long.class));
            reports(Done.CODEC, Done.class, "How far it got");
        }

        @Override
        protected void write(ActionRequest request, ItemImport action) {
            request.set(rows, action.rows());
        }

        @Override
        protected ItemImport read(ActionRequest request) {
            return new ItemImport()
                    .withRows(request.get(rows));
        }

        @Override
        protected Outcome outcome(ApiReply<Long> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
