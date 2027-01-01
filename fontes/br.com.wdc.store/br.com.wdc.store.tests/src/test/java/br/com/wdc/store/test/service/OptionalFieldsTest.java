package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;

import java.io.StringWriter;
import java.util.function.Consumer;

import org.junit.Test;

import com.google.gson.stream.JsonWriter;

import br.com.wdc.framework.commons.gson.JsonExtensibleObjectOutput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.api.purchase.ReceiptQuery.ReceiptLine;

/** An optional field with no value is left out of the message, never written as {@code null}. */
public class OptionalFieldsTest {

    private static String json(Consumer<ExtensibleObjectOutput> writer) {
        var out = new StringWriter();
        var json = new JsonExtensibleObjectOutput(new JsonWriter(out));
        writer.accept(json);
        json.flush();
        return out.toString();
    }

    @Test
    public void aProductWithoutItsDescription_goesWithoutTheField() {
        assertEquals("{\"id\":1,\"name\":\"Ball\",\"price\":16.0}",
                json(out -> ProductItem.CODEC.write(out, new ProductItem(1L, "Ball", 16.0, null))));
        assertEquals("{\"id\":1,\"name\":\"Ball\",\"price\":16.0,\"description\":\"Round\"}",
                json(out -> ProductItem.CODEC.write(out, new ProductItem(1L, "Ball", 16.0, "Round"))));
    }

    @Test
    public void aReceiptLineWithoutItsProductsName_goesWithoutTheField() {
        assertEquals("{\"id\":7,\"price\":2.5,\"quantity\":3}",
                json(out -> ReceiptLine.CODEC.write(out, new ReceiptLine(7L, null, 2.5, 3))));
    }
}
