package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.tools.ToolProvider;

import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import br.com.wdc.framework.cube.Scope;

/** A list's order the scopes carry: its terms over the enum of its fields, in every client's contract. */
public class ViewContractSortTest {

    @ClassRule
    public static final TemporaryFolder TEMP = new TemporaryFolder();

    private static final GeneratedFiles FILES = GenerateViewContract.render(new GenerateViewContract.Config(Path.of(""))
            .withPresentation("br.com.wdc.framework.codegen.sample")
            .withClassLoader(ViewContractSortTest.class.getClassLoader())
            .withFrameworkScopes(List.<Class<? extends Scope>> of())
            .withSources(Path.of("src/test/java"))
            .withTypeScript(Path.of("ts"))
            .withDart(Path.of("dart"))
            .withJava("client", Path.of("java")));

    @Test
    public void typeScript_aTermIsItsFieldAndItsDirection_andTheEventSendsTheirNames() {
        var scope = FILES.content("ts/campaign/CampaignListScope.ts");
        assertTrue(scope, scope.contains("import type { CampaignSort } from \"./CampaignSort\""));
        assertTrue(scope, scope.contains("  sort?: Array<{ field: CampaignSort; descending: boolean }>\n"));
        assertTrue(scope, scope.contains("  first?: { field: CampaignSort; descending: boolean }\n"));
        assertTrue(scope, scope.contains(
                "readonly onSort = (sort: Array<{ field: CampaignSort; descending: boolean }>): void => {"));
        assertTrue(scope, scope.contains("sort.map((t) => (t.descending ? t.field + \":desc\" : t.field)).join(\",\")"));
    }

    @Test
    public void dart_aTermOfTheWire_readByItsEnum() {
        var wire = FILES.content("dart/wire.dart");
        assertTrue(wire, wire.contains("final class SortTerm<F extends Enum> {"));
        var scope = FILES.content("dart/campaign/campaign_list_scope.dart");
        assertTrue(scope, scope.contains("List<SortTerm<CampaignSort>>? get sort =>"));
        assertTrue(scope, scope.contains("wireList(json['sort'], (e) => wireSortTerm(e, CampaignSort.of))"));
        assertTrue(scope, scope.contains("wireSortText(sort, (f) => f.wire)"));
    }

    @Test
    public void java_theClientsCompile_asJava8() throws IOException {
        var root = TEMP.newFolder("java").toPath();
        var sources = new ArrayList<String>(List.of("--release", "8", "-Xlint:-options", "-d", TEMP.newFolder(
                "classes")
                .toString()));
        for (var file : FILES.files()
                .entrySet()) {
            if (file.getKey()
                    .startsWith("java")) {
                var target = root.resolve(file.getKey()
                        .toString());
                Files.createDirectories(target.getParent());
                Files.writeString(target, file.getValue());
                sources.add(target.toString());
            }
        }
        assertEquals("the generated Java compiles", 0, ToolProvider.getSystemJavaCompiler()
                .run(null, null, null, sources.toArray(String[]::new)));
        var scope = FILES.content("java/client/contract/campaign/CampaignListScopeContract.java");
        assertTrue(scope, scope.contains("List<ViewContract.SortTerm<CampaignSortContract>>"));
        assertTrue(scope, scope.contains("ViewContract.Wire.sortText(sort)"));
    }
}
