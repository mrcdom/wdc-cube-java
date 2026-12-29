package br.com.wdc.framework.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import org.junit.Test;

/** What the annotation processor refuses: each refusal a compile error on what causes it. */
public class JsonRecordProcessorTest {

    @Test
    public void aRecordOfTheTypesItWrites_compiles() throws IOException {
        assertEquals(List.of(), errorsOf("""
                @JsonRecord
                public record Item(String name, java.util.List<Long> ids) {
                    public static final JsonCodec<Item> CODEC = ItemCodec.INSTANCE;
                }
                """));
    }

    @Test
    public void aComponentOfAnotherType_isAnErrorOnTheComponent() throws IOException {
        var errors = errorsOf("""
                @JsonRecord
                public record Item(String name, java.util.Map<String, String> tags) {
                    public static final JsonCodec<Item> CODEC = ItemCodec.INSTANCE;
                }
                """);

        assertEquals(1, errors.size());
        assertTrue(errors.get(0), errors.get(0).startsWith("No codec for java.util.Map<java.lang.String, "
                + "java.lang.String>: a @JsonRecord's component is a text"));
    }

    @Test
    public void aPrimitiveComponent_isRefused_forItCannotBeAbsent() throws IOException {
        var errors = errorsOf("""
                @JsonRecord
                public record Item(int count) {
                    public static final JsonCodec<Item> CODEC = ItemCodec.INSTANCE;
                }
                """);

        assertEquals(List.of("A @JsonRecord's component is a boxed type (Integer): a value of the JSON may be "
                + "absent, and a primitive cannot"), errors);
    }

    @Test
    public void aComponentBothRequiredAndNullable_isRefused() throws IOException {
        var errors = errorsOf("""
                @JsonRecord
                public record Item(@br.com.wdc.framework.api.JsonField(required = true, nullable = true)
                        java.util.List<Long> ids) {
                    public static final JsonCodec<Item> CODEC = ItemCodec.INSTANCE;
                }
                """);

        assertEquals(List.of("A component is either required or nullable"), errors);
    }

    @Test
    public void aRecordWithoutItsCodecField_isToldWhatToDeclare() throws IOException {
        var errors = errorsOf("""
                @JsonRecord
                public record Item(String name) {
                }
                """);

        assertEquals(List.of("A @JsonRecord hands out its codec: declare public static final JsonCodec<Item> CODEC = "
                + "ItemCodec.INSTANCE;"), errors);
    }

    @Test
    public void aClassMarked_isRefused() throws IOException {
        var errors = errorsOf("""
                @JsonRecord
                public final class Item {
                }
                """);

        assertEquals(List.of("@JsonRecord marks a record"), errors);
    }

    /** The errors of compiling {@code source}, in the package {@code sample}, with the processor. */
    private static List<String> errorsOf(String source) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        var out = Files.createTempDirectory("json-record");
        var file = new SimpleJavaFileObject(URI.create("string:///sample/Item.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return "package sample;\n\nimport br.com.wdc.framework.api.JsonCodec;\n"
                        + "import br.com.wdc.framework.api.JsonRecord;\n\n" + source;
            }
        };
        var options = List.of("-classpath", System.getProperty("java.class.path"), "-d", out.toString(),
                "-s", out.toString(), "-processor", "br.com.wdc.framework.api.processor.JsonRecordProcessor");
        compiler.getTask(null, null, diagnostics, options, null, List.of(file)).call();
        var errors = new ArrayList<String>();
        for (var diagnostic : diagnostics.getDiagnostics()) {
            // what javac adds when the codec a refused record names was not written
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR
                    && !diagnostic.getMessage(Locale.ROOT).startsWith("cannot find symbol")) {
                errors.add(diagnostic.getMessage(Locale.ROOT));
            }
        }
        return errors;
    }

}
