package br.com.wdc.store.test.schema;

import org.junit.Test;

import br.com.wdc.framework.codegen.GenerateJooqSchema;
import br.com.wdc.store.scripts.codegen.StoreCodegen;

/** The committed jOOQ classes are what the schema {@code DBCreate} makes gives. */
public class JooqSchemaTest {

    @Test
    public void theJooqClasses_areWhatTheSchemaMakes() throws Exception {
        GenerateJooqSchema.assertFresh(StoreCodegen.jooqSchema());
    }
}
