package br.com.wdc.framework.api.server.sample;

import java.util.List;

import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/**
 * Reports one step, kept in {@code seen} as it was reported, and answers 1.
 *
 * @param <A> the action, one that reports an {@link ItemImport.Done}
 */
public final class ReportOnceImpl<A extends ApiAction.Reporting<?, ItemImport.Done>> implements ApiCall<A, Long> {

    private final List<ItemImport.Done> seen;
    private final ApiContext context;

    /** @param seen where each report goes as it was made, before any codec */
    public ReportOnceImpl(List<ItemImport.Done> seen, ApiContext context) {
        this.seen = seen;
        this.context = context;
    }

    @Override
    public Long run(A action) {
        var done = new ItemImport.Done(1, 1);
        this.seen.add(done);
        this.context.progress(action)
                .report(done);
        return 1L;
    }
}
