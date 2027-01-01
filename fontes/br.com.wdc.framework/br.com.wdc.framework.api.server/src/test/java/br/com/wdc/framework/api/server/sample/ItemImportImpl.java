package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Imports the rows one by one, reporting each, and stops at the next row once it is no longer wanted. */
public final class ItemImportImpl implements ApiCall<ItemImport, Long> {

    private final ItemImports imports;
    private final ApiContext context;

    public ItemImportImpl(ItemImports imports, ApiContext context) {
        this.imports = imports;
        this.context = context;
    }

    @Override
    public Long run(ItemImport action) {
        var progress = this.context.progress(action);
        var total = action.rows();
        for (var row = 1; row <= total; row++) {
            if (this.imports.gated) {
                this.imports.awaitGate();
            }
            if (!progress.wanted()) {
                this.imports.stoppedUnwanted.set(true);
                throw new ApiException(Api.Error.UNAVAILABLE);
            }
            this.imports.rowsDone.incrementAndGet();
            progress.report(new ItemImport.Done(row, total));
        }
        return (long) total;
    }
}
