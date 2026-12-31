package br.com.wdc.store.test.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.store.persistence.impl.repository.ProductImageCache;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The product images changed here are told (after the commit), for the other backend instances to drop theirs; the
 * ones dropped because another instance changed them are not told again.
 */
public class ProductImageChangesTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private final List<Long> told = Collections.synchronizedList(new ArrayList<>());
    private Registration registration;

    @Before
    public void listen() {
        registration = ProductImageCache.onChanged(told::add);
    }

    @After
    public void stopListening() {
        registration.remove();
    }

    @Test
    public void anImageChangedHere_isTold_afterTheCommit() {
        var products = ProductRepository.BEAN.get();
        var image = new byte[] { 4, 5, 6 };

        StoreTransactions.BEAN.get().required(tx -> {
            products.updateImage(DBReset.THREAD_SEAL_TAPE_ID, image);
            assertEquals("not before the commit", List.of(), told);
        });

        assertEquals(List.of(DBReset.THREAD_SEAL_TAPE_ID), told);
        assertArrayEquals(image, products.fetchImage(DBReset.THREAD_SEAL_TAPE_ID));
    }

    @Test
    public void aScaledImage_isKept_andDroppedWithItsOriginal() throws Exception {
        var products = ProductRepository.BEAN.get();
        var large = png(200, 100);
        StoreTransactions.BEAN.get().required(tx -> products.updateImage(DBReset.THREAD_SEAL_TAPE_ID, large));

        var scaled = products.fetchImage(DBReset.THREAD_SEAL_TAPE_ID, 50);
        assertEquals(50, ImageIO.read(new ByteArrayInputStream(scaled)).getWidth());
        assertSame("scaled once, then kept", scaled, products.fetchImage(DBReset.THREAD_SEAL_TAPE_ID, 50));

        var other = png(300, 300);
        StoreTransactions.BEAN.get().required(tx -> products.updateImage(DBReset.THREAD_SEAL_TAPE_ID, other));
        assertEquals("scaled again from the new image", 50, ImageIO.read(new ByteArrayInputStream(products
                .fetchImage(DBReset.THREAD_SEAL_TAPE_ID, 50))).getHeight());
        assertThrows(InvalidRequestException.class, () -> products.fetchImage(DBReset.THREAD_SEAL_TAPE_ID, 0));
    }

    private static byte[] png(int width, int height) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "PNG", out);
        return out.toByteArray();
    }

    @Test
    public void anImageChangedElsewhere_isDropped_withoutTellingAgain() {
        var products = ProductRepository.BEAN.get();
        products.fetchImage(DBReset.THREAD_SEAL_TAPE_ID);

        ProductImageCache.evict(DBReset.THREAD_SEAL_TAPE_ID);
        ProductImageCache.clear();

        assertEquals(List.of(), told);
    }
}
