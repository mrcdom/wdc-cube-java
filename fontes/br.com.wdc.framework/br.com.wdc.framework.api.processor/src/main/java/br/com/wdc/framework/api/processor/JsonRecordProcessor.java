package br.com.wdc.framework.api.processor;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;

/**
 * Writes the {@code JsonCodec} of each record marked {@code @JsonRecord} ({@code framework-api}): a class of the
 * record's package, named by the record's enclosing types and its own name followed by {@code Codec}, with a
 * {@code write} that names each component and a {@code read} that switches over the names. The code is plain Java,
 * with no reflection, so it compiles to TeaVM. A component of a type it cannot write is a compile error on that
 * component.
 */
@SupportedAnnotationTypes(JsonRecordProcessor.JSON_RECORD)
public final class JsonRecordProcessor extends AbstractProcessor {

    static final String API = "br.com.wdc.framework.api";
    static final String JSON_RECORD = API + ".JsonRecord";
    static final String JSON_FIELD = API + ".JsonField";
    static final String CODECS = "Codecs";
    static final String JSON_CODEC = API + ".JsonCodec";

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        for (var annotation : annotations) {
            for (var element : round.getElementsAnnotatedWith(annotation)) {
                if (element.getKind() != ElementKind.RECORD) {
                    error(element, "@JsonRecord marks a record");
                    continue;
                }
                var record = (TypeElement) element;
                try {
                    write(record);
                } catch (Refused refused) {
                    error(refused.element, refused.getMessage());
                } catch (IOException e) {
                    error(record, "Could not write the codec of " + record.getQualifiedName() + ": " + e.getMessage());
                }
            }
        }
        return true;
    }

    private void write(TypeElement record) throws IOException {
        if (record.getModifiers().contains(Modifier.PRIVATE)) {
            throw new Refused(record, "A @JsonRecord is not private: its codec, a class of its package, reads it");
        }
        if (!record.getTypeParameters().isEmpty()) {
            throw new Refused(record, "A @JsonRecord has no type parameters: its codec writes one type");
        }
        var pkg = processingEnv.getElementUtils().getPackageOf(record);
        var codecName = codecNameOf(record);
        var recordType = typeName(record.asType());
        var what = what(record);

        var fields = new ArrayList<Field>();
        for (var component : record.getRecordComponents()) {
            fields.add(field(component));
        }
        requireCodecField(record, codecName);

        var out = new StringBuilder();
        if (!pkg.isUnnamed()) {
            out.append("package ").append(pkg.getQualifiedName()).append(";\n\n");
        }
        out.append("import br.com.wdc.framework.api.Codecs;\n");
        out.append("import br.com.wdc.framework.api.JsonCodec;\n");
        out.append("import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;\n");
        out.append("import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;\n\n");
        out.append("/** The JSON of {@link ").append(recordType).append("}, written by the framework's annotation "
                + "processor from its components. */\n");
        out.append("@javax.annotation.processing.Generated(\"").append(JsonRecordProcessor.class.getName())
                .append("\")\n");
        out.append("final class ").append(codecName).append(" implements JsonCodec<")
                .append(recordType).append("> {\n\n");
        out.append("    static final ").append(codecName).append(" INSTANCE = new ").append(codecName)
                .append("();\n\n");
        if (fields.stream().anyMatch(field -> field.required || field.codec.endsWith(", WHAT)"))) {
            out.append("    private static final String WHAT = ").append(literal(what)).append(";\n\n");
        }
        out.append("    private ").append(codecName).append("() {\n    }\n\n");

        // write
        out.append("    @Override\n");
        out.append("    public void write(ExtensibleObjectOutput out, ")
                .append(recordType).append(" value) {\n");
        out.append("        if (value == null) {\n            out.nullValue();\n            return;\n        }\n");
        out.append("        out.beginObject();\n");
        for (var field : fields) {
            var get = "value." + field.component + "()";
            var put = field.required ? CODECS + ".required(" + get + ", " + literal(field.name) + ", WHAT)" : get;
            var indent = "        ";
            if (field.omitNull) {
                out.append("        if (").append(get).append(" != null) {\n");
                indent = "            ";
            }
            out.append(indent).append("out.name(").append(literal(field.name)).append(");\n");
            out.append(indent).append(field.codec).append(".write(out, ").append(put).append(");\n");
            if (field.omitNull) {
                out.append("        }\n");
            }
        }
        out.append("        out.endObject();\n    }\n\n");

        // read
        out.append("    @Override\n");
        out.append("    public ").append(recordType)
                .append(" read(ExtensibleObjectInput in) {\n");
        out.append("        if (").append(CODECS).append(".isNull(in)) {\n            return null;\n        }\n");
        for (var field : fields) {
            out.append("        ").append(field.type).append(" ").append(field.local).append(" = null;\n");
        }
        out.append("        in.beginObject();\n");
        out.append("        while (in.hasNext()) {\n");
        out.append("            switch (in.nextName()) {\n");
        for (var field : fields) {
            out.append("                case ").append(literal(field.name)).append(" -> ").append(field.local)
                    .append(" = ").append(field.codec).append(".read(in);\n");
        }
        out.append("                default -> in.skipValue();\n");
        out.append("            }\n        }\n");
        out.append("        in.endObject();\n");
        out.append("        return new ").append(recordType).append("(");
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);
            out.append(i == 0 ? "\n                " : ",\n                ");
            var value = field.local;
            if (field.emptyWhenAbsent) {
                value = "(" + value + " == null ? java.util.List.of() : " + value + ")";
            }
            if (field.required) {
                value = CODECS + ".required(" + field.local + ", " + literal(field.name) + ", WHAT)";
            }
            out.append(value);
        }
        out.append(");\n    }\n\n}\n");

        var name = pkg.isUnnamed() ? codecName : pkg.getQualifiedName() + "." + codecName;
        var file = processingEnv.getFiler().createSourceFile(name, record);
        try (Writer writer = file.openWriter()) {
            writer.write(out.toString());
        }
    }

    /** What the record declares: {@code public static final JsonCodec<R> CODEC = XxxCodec.INSTANCE}. */
    private void requireCodecField(TypeElement record, String codecName) {
        for (var member : record.getEnclosedElements()) {
            if (member.getKind() == ElementKind.FIELD && member.getSimpleName().contentEquals("CODEC")
                    && member.getModifiers().contains(Modifier.STATIC)) {
                return;
            }
        }
        throw new Refused(record, "A @JsonRecord hands out its codec: declare public static final JsonCodec<"
                + record.getSimpleName() + "> CODEC = " + codecName + ".INSTANCE;");
    }

    private Field field(RecordComponentElement component) {
        var type = component.asType();
        var name = component.getSimpleName().toString();
        var jsonName = name;
        var required = false;
        var omitNull = false;
        var nullable = false;
        var mirror = annotation(component, JSON_FIELD);
        if (mirror != null) {
            var given = (String) value(mirror, "name", "");
            if (!given.isBlank()) {
                jsonName = given;
            }
            required = (Boolean) value(mirror, "required", Boolean.FALSE);
            omitNull = (Boolean) value(mirror, "omitNull", Boolean.FALSE);
            nullable = (Boolean) value(mirror, "nullable", Boolean.FALSE);
        }
        if (required && nullable) {
            throw new Refused(component, "A component is either required or nullable");
        }
        if (type.getKind().isPrimitive()) {
            throw new Refused(component, "A @JsonRecord's component is a boxed type (" + boxed(type)
                    + "): a value of the JSON may be absent, and a primitive cannot");
        }
        var list = isList(type);
        String codec;
        if (list) {
            var item = ((DeclaredType) type).getTypeArguments().get(0);
            codec = CODECS + ".listOf(" + codecOf(item, component) + ", " + literal(jsonName) + ", WHAT)";
        } else {
            codec = codecOf(type, component);
        }
        return new Field(name, jsonName, "_" + name, typeName(type), codec, list && !nullable, required, omitNull);
    }

    /** The expression of the codec of a value of {@code type}. */
    private String codecOf(TypeMirror type, Element where) {
        if (type.getKind() == TypeKind.ARRAY) {
            if (((ArrayType) type).getComponentType().getKind() == TypeKind.BYTE) {
                return CODECS + ".BYTES";
            }
            throw refused(type, where);
        }
        if (type.getKind() != TypeKind.DECLARED) {
            throw refused(type, where);
        }
        var element = (TypeElement) ((DeclaredType) type).asElement();
        var name = element.getQualifiedName().toString();
        switch (name) {
            case "java.lang.String":
                return CODECS + ".STRING";
            case "java.lang.Long":
                return CODECS + ".LONG";
            case "java.lang.Integer":
                return CODECS + ".INT";
            case "java.lang.Boolean":
                return CODECS + ".BOOLEAN";
            case "java.lang.Double":
                return CODECS + ".DOUBLE";
            case "java.time.LocalDate":
                return CODECS + ".DATE";
            case "java.time.LocalDateTime":
                return CODECS + ".DATE_TIME";
            case "java.time.LocalTime":
                return CODECS + ".TIME";
            case "br.com.wdc.framework.commons.lang.SortTerm": {
                var fields = ((DeclaredType) type).getTypeArguments();
                if (fields.size() != 1 || fields.get(0).getKind() != TypeKind.DECLARED) {
                    throw refused(type, where);
                }
                return CODECS + ".sortTermOf(" + typeName(fields.get(0)) + ".values())";
            }
            default:
                break;
        }
        if (hasCodecField(element)) {
            return typeName(processingEnv.getTypeUtils().erasure(type)) + ".CODEC";
        }
        if (element.getKind() == ElementKind.ENUM) {
            return CODECS + ".enumOf(" + typeName(type) + "::valueOf)";
        }
        if (annotation(element, JSON_RECORD) != null) {
            // its own processing says what it lacks
            return typeName(type) + ".CODEC";
        }
        throw refused(type, where);
    }

    private Refused refused(TypeMirror type, Element where) {
        return new Refused(where, "No codec for " + typeName(type) + ": a @JsonRecord's component is a text, a Long, "
                + "an Integer, a Boolean, a Double, byte[], a LocalDate, a LocalDateTime, a LocalTime, a SortTerm, an "
                + "enum, a type with a static CODEC, or a List of them; a record with another keeps a codec written "
                + "by hand");
    }

    private static boolean hasCodecField(TypeElement element) {
        for (var member : element.getEnclosedElements()) {
            if (member.getKind() == ElementKind.FIELD && member.getSimpleName().contentEquals("CODEC")
                    && member.getModifiers().contains(Modifier.STATIC)
                    && ((VariableElement) member).asType().getKind() == TypeKind.DECLARED
                    && ((TypeElement) ((DeclaredType) ((VariableElement) member).asType()).asElement())
                            .getQualifiedName().contentEquals(JSON_CODEC)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isList(TypeMirror type) {
        return type.getKind() == TypeKind.DECLARED
                && ((TypeElement) ((DeclaredType) type).asElement()).getQualifiedName().contentEquals("java.util.List")
                && ((DeclaredType) type).getTypeArguments().size() == 1;
    }

    /** {@code ProductStructs.ProductItem} → {@code ProductStructsProductItemCodec}. */
    static String codecNameOf(TypeElement record) {
        var name = new StringBuilder("Codec");
        Element element = record;
        while (element instanceof TypeElement type) {
            name.insert(0, type.getSimpleName());
            element = type.getEnclosingElement();
        }
        return name.toString();
    }

    /** {@code @JsonRecord(what)}, or the record's name in words: {@code PurchaseLine} → {@code "the purchase line"}. */
    private static String what(TypeElement record) {
        var mirror = annotation(record, JSON_RECORD);
        var given = mirror == null ? "" : (String) value(mirror, "what", "");
        if (!given.isBlank()) {
            return given;
        }
        var words = new StringBuilder("the");
        var simple = record.getSimpleName().toString();
        for (int i = 0; i < simple.length(); i++) {
            var c = simple.charAt(i);
            if (Character.isUpperCase(c)) {
                words.append(' ').append(Character.toLowerCase(c));
            } else {
                words.append(c);
            }
        }
        return words.toString();
    }

    /** The type's name as source writes it: qualified, with its arguments. */
    private String typeName(TypeMirror type) {
        if (type.getKind() == TypeKind.ARRAY) {
            return typeName(((ArrayType) type).getComponentType()) + "[]";
        }
        if (type.getKind().isPrimitive()) {
            return type.getKind().name().toLowerCase(Locale.ROOT);
        }
        if (type.getKind() != TypeKind.DECLARED) {
            return type.toString();
        }
        var declared = (DeclaredType) type;
        var name = new StringBuilder(((TypeElement) declared.asElement()).getQualifiedName());
        List<? extends TypeMirror> arguments = declared.getTypeArguments();
        if (!arguments.isEmpty()) {
            name.append('<');
            for (int i = 0; i < arguments.size(); i++) {
                name.append(i == 0 ? "" : ", ").append(typeName(arguments.get(i)));
            }
            name.append('>');
        }
        return name.toString();
    }

    private String boxed(TypeMirror primitive) {
        return processingEnv.getTypeUtils().boxedClass((javax.lang.model.type.PrimitiveType) primitive)
                .getSimpleName().toString();
    }

    private static AnnotationMirror annotation(Element element, String type) {
        for (var mirror : element.getAnnotationMirrors()) {
            if (((TypeElement) mirror.getAnnotationType().asElement()).getQualifiedName().contentEquals(type)) {
                return mirror;
            }
        }
        return null;
    }

    private static Object value(AnnotationMirror mirror, String name, Object byDefault) {
        for (var entry : mirror.getElementValues().entrySet()) {
            ExecutableElement key = entry.getKey();
            if (key.getSimpleName().contentEquals(name)) {
                AnnotationValue value = entry.getValue();
                return value.getValue();
            }
        }
        return byDefault;
    }

    private static String literal(String text) {
        var out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            var c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                default -> out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private void error(Element element, String message) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
    }

    /** A component, as the codec writes and reads it. */
    private record Field(String component, String name, String local, String type, String codec,
            boolean emptyWhenAbsent, boolean required, boolean omitNull) {
    }

    /** What the processor refuses, on the element that causes it. */
    private static final class Refused extends RuntimeException {

        private static final long serialVersionUID = 1L;

        final transient Element element;

        Refused(Element element, String message) {
            super(message, null, false, false);
            this.element = element;
        }
    }

}
