package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/** The product screen tells the step the image being sent is at, and stops once the image is saved or refused. */
public class ProductImageProgressTest extends BasePresentationTest {

    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3 };

    private ProductViewMock openProductAs(String userName) {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get())).scope.onEnter.run(userName, userName);

        var homeView = HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        homeView.getProductsPanelScope().onOpenProduct.run(DBReset.FLASH_DRIVE_2GB_ID);

        homeView = HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        return ProductViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
    }

    @Test
    public void theImageBeingSent_tellsItsStep_untilItIsSaved() throws InterruptedException {
        var productView = openProductAs("admin");
        this.app.holdOffTurn();
        var seen = new ArrayList<Message>();
        var file = this.app.keepClientFile("new.png", "image/png", PNG.length, () -> {
            this.app.runHeld(1); // the turn of the report "reading", while the image is read
            seen.add(productView.scope.imageProgress.get());
            return PNG;
        });

        productView.scope.onChangeImage.run(file);
        this.app.runHeldOffTurn(0); // the call: reads the image, then saves it

        assertEquals("While the image is read, the screen says so", List.of(Messages.productImageReading()), seen);
        assertNull("Saved: no step is shown", productView.scope.imageProgress.get());
        var done = (AlertScope<?>) this.app.getDialogs().current();
        assertEquals(AlertSeverity.SUCCESS, done.severity.get());
        assertEquals(Messages.productImageChanged("2GB Flash Drive"), done.message.get());
        assertEquals("the views fetch the image again", Integer.valueOf(1), productView.scope.imageVersion.get());
    }

    @Test
    public void anImageThatCannotBeRead_isTold_andNoStepIsLeft() throws InterruptedException {
        var productView = openProductAs("admin");
        this.app.holdOffTurn();
        var file = this.app.keepClientFile("new.png", "image/png", PNG.length, () -> {
            this.app.runHeld(1);
            throw new java.io.IOException("the disk went away");
        });

        productView.scope.onChangeImage.run(file);
        this.app.runHeldOffTurn(0);

        assertNull(productView.scope.imageProgress.get());
        assertEquals("an image refused leaves the image as it was", Integer.valueOf(0),
                productView.scope.imageVersion.get());
        assertEquals("error.product.imageInvalid", productView.scope.error.message()
                .key());
    }
}
