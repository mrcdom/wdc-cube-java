package br.com.wdc.framework.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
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

/** A form's fields: each one a writer of the emitter, one kept for the next event, one live as a silent event. */
public class ViewContractFieldTest {

    @ClassRule
    public static final TemporaryFolder TEMP = new TemporaryFolder();

    private static final GeneratedFiles FILES = GenerateViewContract.render(new GenerateViewContract.Config(Path.of(""))
            .withPresentation("br.com.wdc.framework.codegen.sample")
            .withClassLoader(ViewContractFieldTest.class.getClassLoader())
            .withFrameworkScopes(List.<Class<? extends Scope>> of())
            .withSources(Path.of("src/test/java"))
            .withTypeScript(Path.of("ts"))
            .withDart(Path.of("dart"))
            .withJava("client", Path.of("java")));

    @Test
    public void typeScript_aFieldIsReadInTheState_andWrittenByItsEmitter() {
        var scope = FILES.content("ts/campaign/CampaignFormScope.ts");
        assertTrue(scope, scope.contains("  name?: string\n"));
        assertTrue(scope, scope.contains("  budget?: number\n"));
        var name = section(scope, "readonly name = ", "  }\n");
        assertTrue(name, name.contains("bridge.setField(vsid, \"name\", name)"));
        assertFalse("A field kept for the next event sends nothing of its own", name.contains("submit"));
        var budget = section(scope, "readonly budget = ", "  }\n");
        assertTrue(budget, budget.contains("bridge.setField(vsid, \"budget\", budget)"));
        assertTrue(budget, budget.contains("bridge.submitSilent(vsid, 2)"));
        assertTrue("The events by code, then the fields kept", scope.indexOf("readonly onSave") < scope.indexOf(
                "readonly budget") && scope.indexOf("readonly budget") < scope.indexOf("readonly name"));
    }

    @Test
    public void dart_aFieldIsWrittenByItsEmitter() {
        var scope = FILES.content("dart/campaign/campaign_form_scope.dart");
        var name = section(scope, "  void name(", "  }\n");
        assertTrue(name, name.contains("view.setField('name', name);"));
        assertFalse(name, name.contains("submit"));
        var budget = section(scope, "  void budget(", "  }\n");
        assertTrue(budget, budget.contains("view.submitSilent(2);"));
        assertTrue(scope, section(scope, "  void status(", "  }\n").contains("status?.wire"));
    }

    @Test
    public void java_aKeptFieldGoesToTheSinksKeep_andTheClientsCompile() throws IOException {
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
        var scope = FILES.content("java/client/contract/campaign/CampaignFormScopeContract.java");
        var name = section(scope, "public void name(", "}\n");
        assertTrue(name, name.contains("sink.state(\"name\", form.get(\"name\"));"));
        assertTrue(name, name.contains("sink.keep(form);"));
        assertTrue(scope, section(scope, "public void budget(", "}\n").contains("sink.sendSilent(2, form);"));
    }

    @Test
    public void aDayAMomentAndATime_areTheirIsoTypesInEveryClient() {
        var ts = FILES.content("ts/campaign/CampaignFormScope.ts");
        assertTrue(ts, ts.contains("import type { IsoDate, IsoDateTime, IsoTime } from \"../iso\""));
        assertTrue(ts, ts.contains("  startsOn?: IsoDate\n"));
        assertTrue(ts, ts.contains("  madeAt?: IsoDateTime\n"));
        assertTrue(ts, ts.contains("  sendsAt?: IsoTime\n"));
        assertTrue(ts, section(ts, "readonly onMoveTo = ", "  }\n").contains("(day: IsoDate | null)"));
        var iso = FILES.content("ts/iso.ts");
        assertTrue(iso, iso.contains("export type IsoDate = string & { readonly __iso: \"date\" }"));
        assertTrue(iso, iso.contains("export const IsoDate = {"));

        var dart = FILES.content("dart/campaign/campaign_form_scope.dart");
        assertTrue(dart, dart.contains("IsoDate.of("));
        assertTrue(dart, dart.contains("IsoDateTime? get madeAt => IsoDateTime.of(json['madeAt']);"));
        assertTrue(dart, section(dart, "  void onMoveTo(", "  }\n").contains("IsoDate? day"));

        var java = FILES.content("java/client/contract/campaign/CampaignFormScopeContract.java");
        assertTrue(java, java.contains("String startsOn"));
        assertTrue(java, java.contains("String madeAt"));
    }

    @Test
    public void aMarkedFieldsMark_isAPropOfTheStateBesideIt_typedByTheMark() {
        var ts = FILES.content("ts/campaign/CampaignFormScope.ts");
        assertTrue(ts, ts.contains("  nameError?: CampaignNote\n"));
        assertFalse("A field with no mark has none", ts.contains("budgetError"));
        var dart = FILES.content("dart/campaign/campaign_form_scope.dart");
        assertTrue(dart, dart.contains("CampaignNote? get nameError"));
        var java = FILES.content("java/client/contract/campaign/CampaignFormScopeContract.java");
        assertTrue(java, java.contains("nameError"));
    }

    @Test
    public void aMarkNamedLikeAnotherField_isRefused() {
        var failure = assertThrows(IllegalStateException.class, () -> GenerateViewContract.render(
                new GenerateViewContract.Config(Path.of(""))
                        .withPresentation("br.com.wdc.framework.codegen.badmark")
                        .withClassLoader(ViewContractFieldTest.class.getClassLoader())
                        .withFrameworkScopes(List.<Class<? extends Scope>> of())
                        .withSources(Path.of("src/test/java"))
                        .withTypeScript(Path.of("ts"))));
        // the scope itself refuses it, when it is made: the mark is a prop of its own name
        Throwable refusal = failure;
        while (refusal.getCause() != null) {
            refusal = refusal.getCause();
        }
        assertEquals("NoteScope.titleError is declared twice: each prop goes to the client by its own name",
                refusal.getMessage());
    }

    @Test
    public void aFormFieldHoldsAScalarOrAnEnum_sinceItsWriterKeepsTheStateWithTheValueItSends() {
        var failure = assertThrows(IllegalStateException.class, () -> GenerateViewContract.render(
                new GenerateViewContract.Config(Path.of(""))
                        .withPresentation("br.com.wdc.framework.codegen.badfield")
                        .withClassLoader(ViewContractFieldTest.class.getClassLoader())
                        .withFrameworkScopes(List.<Class<? extends Scope>> of())
                        .withSources(Path.of("src/test/java"))
                        .withTypeScript(Path.of("ts"))));
        assertTrue(failure.getMessage(), failure.getMessage().contains("TagsScope.tags: a form field holds"));
    }

    @Test
    public void aPropThatHoldsPresenters_isRefused_atAnyDepth() {
        var failure = assertThrows(IllegalStateException.class, () -> render("badpresenter"));
        assertTrue(failure.getMessage(), failure.getMessage().contains(
                "TabsScope.tabs would send a Tab to the client, which is no data"));
    }

    @Test
    public void aTransientProp_isRefused() {
        var failure = assertThrows(IllegalStateException.class, () -> render("badtransient"));
        assertTrue(failure.getMessage(), failure.getMessage().contains("RowScope.row is transient"));
    }

    private static GeneratedFiles render(String presentation) {
        return GenerateViewContract.render(new GenerateViewContract.Config(Path.of(""))
                .withPresentation("br.com.wdc.framework.codegen." + presentation)
                .withClassLoader(ViewContractFieldTest.class.getClassLoader())
                .withFrameworkScopes(List.<Class<? extends Scope>> of())
                .withSources(Path.of("src/test/java"))
                .withTypeScript(Path.of("ts")));
    }

    private static String section(String text, String start, String end) {
        var from = text.indexOf(start);
        assertTrue(start + " in\n" + text, from >= 0);
        return text.substring(from, text.indexOf(end, from) + end.length());
    }
}
