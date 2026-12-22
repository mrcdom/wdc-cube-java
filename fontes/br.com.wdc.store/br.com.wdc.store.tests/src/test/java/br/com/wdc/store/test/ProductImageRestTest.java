package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductImageQuery;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/** Over REST: anyone reads a product's image, without a session; a product that does not exist has none. */
public class ProductImageRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    @Test
    public void anyoneReadsAnImage() {
        var image = TestEnvironment.actions(ApiSession.ANONYMOUS).run(new ProductImageQuery()
                .withProductId(DBReset.THREAD_SEAL_TAPE_ID))
                .image();

        assertTrue(image.length > 0);
        assertEquals("the bytes as stored", (byte) 0x89, image[0]);
    }

    @Test
    public void aProductThatDoesNotExist_hasNoImage() {
        try {
            TestEnvironment.actions(ApiSession.ANONYMOUS).run(new ProductImageQuery()
                    .withProductId(999_999L))
                    .image();
            fail("no product, no image");
        } catch (ApiException expected) {
            assertTrue(expected.code(), expected.is(ProductStructs.Error.NOT_FOUND));
        }
    }
}
