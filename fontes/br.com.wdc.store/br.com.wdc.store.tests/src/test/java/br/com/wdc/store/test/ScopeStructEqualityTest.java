package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.scripts.codegen.GenerateViewContract;

/**
 * The structures the scopes carry are equal by value: a prop compares a new value with the one it holds, so a list of
 * equal items loaded again is no change, and a remote client does not get it again.
 */
public class ScopeStructEqualityTest {

    @Test
    public void everyStructureAScopeCarries_isEqualByValue() throws NoSuchMethodException {
        var structs = GenerateViewContract.contract(ViewContractTest.FONTES).structs();
        assertTrue("the scopes carry structures", !structs.isEmpty());
        for (var struct : structs) {
            var type = struct.type();
            if (type.isRecord()) {
                continue;
            }
            assertNotEquals(type.getName() + " needs equals: an equal value set again would go to the client again",
                    Object.class, type.getMethod("equals", Object.class).getDeclaringClass());
            assertNotEquals(type.getName() + " needs hashCode, with its equals", Object.class,
                    type.getMethod("hashCode").getDeclaringClass());
        }
    }

    @Test
    public void aListOfEqualProducts_loadedAgain_isNoChange() {
        var panel = new HomeScope.ProductsPanelScope();
        panel.products.set(List.of(ProductInfo.of(product(12.5))));
        var stamped = panel.products.changedAt();

        var again = List.of(ProductInfo.of(product(12.5)));
        assertNotSame(panel.products.get().get(0), again.get(0));
        panel.products.set(again);

        assertEquals("not stamped again", stamped, panel.products.changedAt());
    }

    @Test
    public void aProductWhosePriceChanged_isAChange() {
        var panel = new HomeScope.ProductsPanelScope();
        panel.products.set(List.of(ProductInfo.of(product(12.5))));
        var stamped = panel.products.changedAt();

        panel.products.set(List.of(ProductInfo.of(product(99.0))));

        assertTrue(panel.products.changedAt() > stamped);
    }

    private static ProductItem product(double price) {
        return new ProductItem(7L, "Mug", price, "A mug");
    }
}
