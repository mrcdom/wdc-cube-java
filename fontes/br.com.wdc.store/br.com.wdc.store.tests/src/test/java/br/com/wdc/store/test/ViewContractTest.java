package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.cube.remote.RemoteBrowserPresenter;
import br.com.wdc.store.scripts.codegen.GenerateViewContract;

/**
 * The remote views' contract each client compiles against is the one the presentation's scopes declare: one file per
 * top-level scope and per structure, under {@code generated/contract} (React, Flutter) and {@code <client>.contract}
 * (the Java clients). When a scope changes its events, their values, its fields or its class id, run
 * {@code GenerateViewContract} and commit what it writes.
 */
public class ViewContractTest {

    static final Path FONTES = Path.of("../..").toAbsolutePath().normalize();

    @Test
    public void theCommittedContractMatchesTheScopes() throws IOException {
        var output = GenerateViewContract.render(FONTES);
        for (var file : output.files().entrySet()) {
            var path = FONTES.resolve(file.getKey());
            assertTrue(file.getKey() + " is missing: run GenerateViewContract", Files.isRegularFile(path));
            var onDisk = Files.readString(path, StandardCharsets.UTF_8);
            assertEquals(file.getKey() + " is stale: run GenerateViewContract", file.getValue(), onDisk);
        }
        assertEquals("No scope makes these files any more: run GenerateViewContract, which deletes them",
                java.util.List.of(), GenerateViewContract.leftOvers(FONTES, output));
    }

    @Test
    public void eachTopLevelScope_isAFileOfItsOwn_withTheScopesNestedInIt() {
        var files = GenerateViewContract.render(FONTES).files().keySet().stream().map(Path::toString).toList();
        var cart = "presenter/restricted/cart/";
        assertTrue(files.stream().anyMatch(f -> f.endsWith("generated/contract/" + cart + "CartScope.ts")));
        assertTrue(files.stream().anyMatch(f -> f.endsWith("generated/contract/" + cart + "cart_scope.dart")));
        assertTrue(files.stream().anyMatch(f -> f.endsWith("/contract/" + cart + "CartScopeContract.java")));
        assertFalse("the cart row goes in its owner's file", files.stream().anyMatch(f -> f.contains("CartItemScope")));
    }

    @Test
    public void everyScopeHasItsOwnClassId_andEveryCodeIsOnce() {
        var scopes = GenerateViewContract.contract(FONTES).scopes();
        assertFalse(scopes.isEmpty());
        var classIds = new HashSet<String>();
        for (var scope : scopes) {
            assertTrue(scope.name() + " repeats a class id", classIds.add(scope.classId()));
            var codes = new HashSet<Integer>();
            for (var event : scope.events()) {
                assertTrue(scope.name() + " repeats the code " + event.code(), codes.add(event.code()));
            }
        }
    }

    @Test
    public void everyScopeOfThePresentation_declaresItsClassId() {
        assertEquals("a scope a client draws declares the id of its view", java.util.List.of(),
                GenerateViewContract.scopesWithoutClassId());
    }

    @Test
    public void twoScopesWithOneClassId_areRefused_andNoneTakesTheBrowsers() {
        var scopes = GenerateViewContract.contract(FONTES).scopes();
        var copy = new GenerateViewContract.ScopeContract(ViewContractTest.class, scopes.get(0).classId(), null,
                List.of(), null);
        var withCopy = new ArrayList<>(scopes);
        withCopy.add(copy);
        var refused = assertThrows(IllegalStateException.class, () -> GenerateViewContract.requireOwnClassIds(withCopy));
        assertTrue(refused.getMessage(), refused.getMessage()
                .contains(scopes.get(0).type().getName()));
        for (var scope : scopes) {
            assertNotEquals(scope.name() + " takes the browser's class id", RemoteBrowserPresenter.BrowserScope.CLASS_ID,
                    scope.classId());
        }
    }

    @Test
    public void aCartRow_declaresWhatItsViewsSend() {
        var row = GenerateViewContract.contract(FONTES).scopes().stream()
                .filter(scope -> scope.name().equals("CartItemScope"))
                .findFirst()
                .orElseThrow();
        assertEquals("c8a1f0e2b7d4", row.classId());
        var modify = row.events().get(1);
        assertEquals("onModifyQuantity", modify.field());
        assertEquals(2, modify.code());
        assertEquals(java.util.List.of("p.quantity"), modify.params());
        assertEquals("quantity", modify.values().get(0).argument());
    }

    @Test
    public void everyValueAndEveryField_hasATypeTheClientsRead() {
        var contract = GenerateViewContract.contract(FONTES);
        for (var scope : contract.scopes()) {
            for (var event : scope.events()) {
                for (var value : event.values()) {
                    assertFalse(scope.name() + "." + event.field() + " sends " + value.name() + " of no known type",
                            value.type() instanceof br.com.wdc.store.scripts.codegen.ViewContractModel.Unknown);
                }
            }
            for (var field : scope.state()) {
                assertFalse(scope.name() + "." + field.name() + " is of no known type",
                        field.type() instanceof br.com.wdc.store.scripts.codegen.ViewContractModel.Unknown);
            }
        }
    }

    @Test
    public void thePassword_goesCiphered() {
        var login = GenerateViewContract.contract(FONTES).scopes().stream()
                .filter(scope -> scope.name().equals("LoginScope"))
                .findFirst()
                .orElseThrow();
        var values = login.events().get(0).values();
        assertTrue(values.stream().anyMatch(value -> value.name().equals("p.password") && value.ciphered()));
        assertTrue(values.stream().anyMatch(value -> value.name().equals("p.userName") && !value.ciphered()));
    }

    @Test
    public void whatTheViewMeasures_goesSilent_andWhatTheUserDoesDoesNot() {
        var output = GenerateViewContract.render(FONTES).files();
        var react = output.entrySet().stream()
                .filter(e -> e.getKey().toString().endsWith("generated/contract/presenter/restricted/home/HomeScope.ts"))
                .map(java.util.Map.Entry::getValue)
                .findFirst()
                .orElseThrow();
        var capacity = react.substring(react.indexOf("onItemSizeCapacityChanged = ("));
        capacity = capacity.substring(0, capacity.indexOf("\n  }"));
        assertTrue(capacity, capacity.contains("bridge.submitSilent(vsid, 3)"));
        var page = react.substring(react.indexOf("onPageChange = ("));
        page = page.substring(0, page.indexOf("\n  }"));
        assertTrue(page, page.contains("bridge.submit(vsid, 2)"));
    }
}
