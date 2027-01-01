package br.com.wdc.store.test.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.BaseBusinessTest;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A product's image is replaced by an administrator, and refused to a customer; the image is judged by its bytes: a
 * PNG or a JPEG, of at most 2 MB.
 */
public class ProductImageUpdateTest extends BaseBusinessTest {

    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3 };
    private static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 4, 5 };

    private static UserSession signIn(String userName) {
        var session = new UserSession(TestEnvironment::actions);
        session.signIn(userName, userName);
        return session;
    }

    private static byte[] imageOf(Long productId) {
        return ProductRepository.BEAN.get()
                .fetchImage(productId);
    }

    @Test
    public void anAdministrator_replacesTheImage() {
        var admin = signIn("admin");

        admin.actions().run(new ProductImageUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withImage(PNG));
        assertArrayEquals(PNG, imageOf(DBReset.FLASH_DRIVE_2GB_ID));

        admin.actions().run(new ProductImageUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withImage(JPEG));
        assertArrayEquals(JPEG, imageOf(DBReset.FLASH_DRIVE_2GB_ID));
    }

    @Test
    public void anAdministrator_isToldTheSteps_theServerReaches() {
        var admin = signIn("admin");
        var steps = new ArrayList<ProductImageUpdate.Step>();

        admin.actions().run(new ProductImageUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withImage(PNG), steps::add);
        assertEquals(List.of(ProductImageUpdate.Step.CHECKING, ProductImageUpdate.Step.SAVING), steps);

        steps.clear();
        assertThrows(ApiException.class, () -> admin.actions().run(new ProductImageUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withImage(new byte[] { 1, 2, 3, 4 }), steps::add));
        assertEquals("an image refused is never saved", List.of(ProductImageUpdate.Step.CHECKING), steps);
    }

    @Test
    public void aCustomer_isForbidden_andTheImageStays() {
        var before = imageOf(DBReset.FLASH_DRIVE_2GB_ID);

        var refused = assertThrows(ApiException.class, () -> signIn("jdoe").actions().run(new ProductImageUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withImage(PNG)));

        assertTrue(refused.code(), refused.is(Api.Error.FORBIDDEN));
        assertArrayEquals(before, imageOf(DBReset.FLASH_DRIVE_2GB_ID));
    }

    @Test
    public void anAdministrator_isRefusedWhatIsNoImage() {
        var admin = signIn("admin");
        var before = imageOf(DBReset.FLASH_DRIVE_2GB_ID);
        var tooLarge = new byte[ProductImageUpdate.MAX_IMAGE + 1];
        System.arraycopy(PNG, 0, tooLarge, 0, PNG.length);

        for (var image : new byte[][] { null, {}, "<svg/>".getBytes(), tooLarge }) {
            var refused = assertThrows(ApiException.class, () -> admin.actions().run(new ProductImageUpdate()
                    .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                    .withImage(image)));
            assertTrue(refused.code(), refused.is(ProductStructs.Error.INVALID_IMAGE));
        }
        assertArrayEquals(before, imageOf(DBReset.FLASH_DRIVE_2GB_ID));
    }

    @Test
    public void anAdministrator_findsNoProductThatDoesNotExist() {
        var refused = assertThrows(ApiException.class, () -> signIn("admin").actions().run(new ProductImageUpdate()
                .withProductId(999_999L)
                .withImage(PNG)));

        assertTrue(refused.code(), refused.is(ProductStructs.Error.NOT_FOUND));
    }

}
