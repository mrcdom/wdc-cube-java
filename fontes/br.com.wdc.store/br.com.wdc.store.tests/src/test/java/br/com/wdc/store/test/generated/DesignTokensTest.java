package br.com.wdc.store.test.generated;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import br.com.wdc.store.design.StoreTokens;
import br.com.wdc.framework.codegen.GenerateDesignTokens;
import br.com.wdc.store.scripts.codegen.StoreCodegen;

/** The design tokens: the generated code of every technology matches {@code tokens.json}. */
public class DesignTokensTest {

    @Test
    public void theGeneratedCodeMatchesTheTokens() {
        GenerateDesignTokens.render(StoreCodegen.tokens()).assertFresh();
    }

    @Test
    public void theBrandIsTheWebShellsBlue() {
        assertEquals(0x0d66d0, StoreTokens.COLOR_PRIMARY);
        assertEquals("#0d66d0", StoreTokens.COLOR_PRIMARY_HEX);
        assertEquals(16, StoreTokens.SPACE_MD);
        assertTrue(StoreTokens.CSS_VARIABLES.contains("--store-color-primary: #0d66d0;"));
    }
}
