package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

import org.junit.Test;

import br.com.wdc.store.scripts.codegen.GenerateViewContract;

/**
 * The remote views' contract each client compiles against ({@code StoreViewContract}, {@code view-contract.ts},
 * {@code view_contract.dart}) is the one the presentation's scopes declare. When a scope changes its events, their
 * values or its class id, run {@code GenerateViewContract} and commit what it writes.
 */
public class ViewContractTest {

    static final Path FONTES = Path.of("../..").toAbsolutePath().normalize();

    @Test
    public void theCommittedContractMatchesTheScopes() throws IOException {
        for (var file : GenerateViewContract.render().entrySet()) {
            var onDisk = Files.readString(FONTES.resolve(file.getKey()), StandardCharsets.UTF_8);
            assertEquals(file.getKey() + " is stale: run GenerateViewContract", file.getValue(), onDisk);
        }
    }

    @Test
    public void everyScopeHasItsOwnClassId_andEveryCodeIsOnce() {
        var scopes = GenerateViewContract.scopes();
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
    public void aCartRow_declaresWhatItsViewsSend() {
        var row = GenerateViewContract.scopes().stream()
                .filter(scope -> scope.name().equals("CartItemScope"))
                .findFirst()
                .orElseThrow();
        assertEquals("c8a1f0e2b7d4", row.classId());
        assertEquals(new GenerateViewContract.EventContract("onModifyQuantity", 2, java.util.List.of("p.quantity")),
                row.events().get(1));
    }
}
