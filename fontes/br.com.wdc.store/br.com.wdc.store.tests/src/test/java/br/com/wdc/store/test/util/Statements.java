package br.com.wdc.store.test.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import org.jooq.ExecuteContext;
import org.jooq.impl.DefaultExecuteListener;

import br.com.wdc.store.persistence.impl.StoreDSLContext;

/**
 * The SQL statements a piece of work sends the database on this thread, in their order: what a test counts to hold a
 * query, or a sign-in, to the trips it takes.
 */
public final class Statements {

    private Statements() {
        // NOOP
    }

    /** What {@code work} answered, and the statements it sent. */
    public record Ran<T>(T result, List<String> sql) {

        public int count() {
            return sql.size();
        }
    }

    /** Runs {@code work} over the module's context with each statement recorded. */
    public static <T> Ran<T> of(Supplier<T> work) {
        var sql = Collections.synchronizedList(new ArrayList<String>());
        var dsl = StoreDSLContext.BEAN.get()
                .configuration()
                .derive(new DefaultExecuteListener() {
                    @Override
                    public void executeStart(ExecuteContext ctx) {
                        sql.add(ctx.sql());
                    }
                })
                .dsl();
        var result = StoreDSLContext.over(dsl, work);
        return new Ran<>(result, List.copyOf(sql));
    }
}
