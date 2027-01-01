package br.com.wdc.framework.api.server;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.ApiType;
import br.com.wdc.framework.api.JsonField;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.lang.SortTerm;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.BinarySchema;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MapSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.NumberSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.PathParameter;
import io.swagger.v3.oas.models.parameters.QueryParameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;

/**
 * The OpenAPI document of the actions a server publishes, made from their contracts (method, route, subject, summary,
 * parameters, body, answer and failures) and from the {@code @Schema} of the records they take and give.
 * <p>
 * Every failure goes as its status and an {@code ApiErrorBody}; each status lists the codes that answer with it. A
 * public action needs no session; the others take the access token as {@code Authorization: Bearer}.
 */
public final class OpenApiWriter {

    /** The version of the specification the document follows: the last of the 3.0 series. */
    static final String SPEC_VERSION = "3.0.3";

    private static final String JSON = "application/json";
    private static final String BEARER = "bearer";
    private static final String ERROR_BODY = "ApiErrorBody";

    private OpenApiWriter() {
        // prevent instantiation
    }

    /**
     * The document, as JSON.
     *
     * @param contracts the actions' contracts
     * @param info      the title, description and version of the API
     * @param server    where the API answers ({@code /api})
     */
    public static String toJson(Collection<? extends ActionContract<?, ?, ?>> contracts, Info info, String server) {
        try {
            return Json.pretty(document(contracts, info, server));
        } catch (RuntimeException e) {
            throw new IllegalStateException("The OpenAPI document could not be written", e);
        }
    }

    /** The document. */
    public static OpenAPI document(Collection<? extends ActionContract<?, ?, ?>> contracts, Info info, String server) {
        var components = new Components()
                .addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("The access token of a sign-in"))
                .addSchemas(ERROR_BODY, errorBodySchema());
        var schemas = new TreeMap<String, Schema<?>>();
        var paths = new TreeMap<String, PathItem>();
        var tags = new TreeMap<String, Tag>();

        var ordered = new ArrayList<ActionContract<?, ?, ?>>(contracts);
        ordered.sort(Comparator.comparing((ActionContract<?, ?, ?> contract) -> contract.route())
                .thenComparing(contract -> contract.method().name()));
        for (var contract : ordered) {
            var subject = contract.subject();
            tags.putIfAbsent(subject, new Tag().name(subject));
            var item = paths.computeIfAbsent(contract.route(), route -> new PathItem());
            item.operation(PathItem.HttpMethod.valueOf(contract.method().name()),
                    operationOf(contract, subject, schemas));
        }
        var taskSchemas = new ArrayList<String>();
        for (var contract : ordered) {
            if (contract.progress() != null) {
                taskSchemas.add(contract.actionName() + "Task");
            }
        }
        if (!taskSchemas.isEmpty()) {
            paths.put(Api.TASKS_ROUTE + "/{task}", tasksPath(taskSchemas));
            tags.putIfAbsent(TASKS_TAG, new Tag().name(TASKS_TAG)
                    .description("Following the task of an action that reports how far it got, asked with `"
                            + Api.PREFER_HEADER + ": " + Api.RESPOND_ASYNC + "`, and saying it is no longer wanted"));
        }
        schemas.forEach(components::addSchemas);

        var api = new OpenAPI()
                .openapi(SPEC_VERSION)
                .info(info)
                .addServersItem(new Server().url(server))
                .components(components)
                .tags(List.copyOf(tags.values()));
        var all = new Paths();
        paths.forEach(all::addPathItem);
        return api.paths(all);
    }

    // :: Operations

    private static final Header SERVER_TIMING = new Header()
            .description("The time the server took, in milliseconds: to carry the action out, then to answer: "
                    + "`" + ApiTiming.SERVER_TIMING_METRIC + ";dur=12.345, total;dur=13.456`")
            .schema(new StringSchema());

    /** What an answer that carried no action out says of its time: a task's, the start of one. */
    private static final Header TOTAL_TIMING = new Header()
            .description("The time the server took to answer, in milliseconds: `total;dur=1.234`")
            .schema(new StringSchema());

    private static Operation operationOf(ActionContract<?, ?, ?> contract, String subject,
            Map<String, Schema<?>> schemas) {
        var operation = new Operation()
                .operationId(contract.actionName())
                .addTagsItem(subject);
        operation.summary(blankToNull(contract.summary()));
        operation.description(blankToNull(contract.description()));

        for (var param : contract.params()) {
            if (param.location() == ActionParam.Location.PATH) {
                operation.addParametersItem(parameterOf(new PathParameter(), param).required(true));
            }
        }
        for (var param : contract.params()) {
            if (param.location() == ActionParam.Location.QUERY) {
                operation.addParametersItem(parameterOf(new QueryParameter(), param));
            }
        }
        if (contract.progress() != null) {
            operation.addParametersItem(new HeaderParameter()
                    .name(Api.PREFER_HEADER)
                    .description("`" + Api.RESPOND_ASYNC + "` answers at once, `202`, with a task to follow at "
                            + "`Location`: its reports while it runs, then this answer")
                    .schema(new StringSchema()._enum(List.of(Api.RESPOND_ASYNC))));
        }
        if (contract.body() != null) {
            var body = contract.body();
            operation.requestBody(new RequestBody()
                    .required(true)
                    .description(blankToNull(body.doc()))
                    .content(new Content().addMediaType(JSON, new MediaType()
                            .schema(schemaOf(body.type(), schemas)))));
        }

        var responses = new ApiResponses();
        var answer = contract.answer();
        if (answer.isNone()) {
            responses.addApiResponse("204", new ApiResponse()
                    .description("Done; no answer")
                    .addHeaderObject(ApiTiming.SERVER_TIMING_HEADER, SERVER_TIMING));
        } else if (answer.isBytes()) {
            responses.addApiResponse("200", new ApiResponse()
                    .description("The bytes")
                    .addHeaderObject(ApiTiming.SERVER_TIMING_HEADER, SERVER_TIMING)
                    .content(new Content().addMediaType("application/octet-stream", new MediaType()
                            .schema(new BinarySchema()))));
        } else {
            responses.addApiResponse("200", new ApiResponse()
                    .description("The answer")
                    .addHeaderObject(ApiTiming.SERVER_TIMING_HEADER, SERVER_TIMING)
                    .content(new Content().addMediaType(JSON, new MediaType()
                            .schema(schemaOf(answer.type(), schemas)))));
        }
        if (contract.progress() != null) {
            var name = contract.actionName() + "Task";
            var progress = contract.progress();
            var report = blankToNull(progress.doc()) == null ? "The last report; null for none yet"
                    : progress.doc() + "; null for none yet";
            schemas.put(name, new ObjectSchema()
                    .description("A task of " + contract.actionName() + ": its id, and its last report")
                    .addProperty("task", new StringSchema().description("The task's id"))
                    .addProperty("progress", nullable(schemaOf(progress.type(), schemas)).description(report))
                    .required(List.of("task", "progress")));
            responses.addApiResponse("202", new ApiResponse()
                    .description("Asked with `" + Api.PREFER_HEADER + ": " + Api.RESPOND_ASYNC
                            + "`: the task to follow")
                    .addHeaderObject("Location", new Header()
                            .description("Where the task is followed")
                            .schema(new StringSchema()))
                    .addHeaderObject("Preference-Applied", new Header()
                            .description("`" + Api.RESPOND_ASYNC + "`: the preference was applied")
                            .schema(new StringSchema()))
                    .addHeaderObject(ApiTiming.SERVER_TIMING_HEADER, TOTAL_TIMING)
                    .content(new Content().addMediaType(JSON, new MediaType()
                            .schema(new Schema<>().$ref(name)))));
        }
        failuresOf(contract).forEach((status, errors) -> responses.addApiResponse(Integer.toString(status),
                new ApiResponse()
                        .description(describe(errors))
                        .content(new Content().addMediaType(JSON, new MediaType()
                                .schema(new Schema<>().$ref(ERROR_BODY))))));
        operation.responses(responses);

        if (contract.isPublic()) {
            // run without a user: no authentication, said, since an operation without security is undefined
            operation.security(new ArrayList<>());
        } else {
            operation.addSecurityItem(new SecurityRequirement().addList(BEARER));
        }
        return operation;
    }

    /**
     * {@code schema} that may be {@code null}. In OpenAPI 3.0 {@code nullable} counts only next to a {@code type}: a
     * reference to a record is wrapped as an object of that record ({@code allOf}), which may be null.
     */
    private static Schema<?> nullable(Schema<?> schema) {
        if (schema.get$ref() == null) {
            return schema.nullable(true);
        }
        return new ObjectSchema()
                .nullable(true)
                .allOf(List.of(schema));
    }

    private static final String TASKS_TAG = "task";

    /** {@code /tasks/{task}}: following the task of an action that reports, and saying it is no longer wanted. */
    private static PathItem tasksPath(List<String> taskSchemas) {
        var id = new PathParameter()
                .name("task")
                .description("The task's id, from the answer that started it")
                .required(true)
                .schema(new StringSchema());
        var running = new ArrayList<Schema>();
        for (var name : taskSchemas) {
            running.add(new Schema<>().$ref(name));
        }
        var notFound = new ApiResponse()
                .description("No such task of the caller's (or no longer kept): " + Api.Error.NOT_FOUND.code())
                .content(new Content().addMediaType(JSON, new MediaType()
                        .schema(new Schema<>().$ref(ERROR_BODY))));
        var expired = new ApiResponse()
                .description(Api.Error.SESSION_EXPIRED.code())
                .content(new Content().addMediaType(JSON, new MediaType()
                        .schema(new Schema<>().$ref(ERROR_BODY))));
        var follow = new Operation()
                .operationId("TaskFollow")
                .addTagsItem(TASKS_TAG)
                .summary("Follows a task")
                .description("While it runs, `202` with its last report; once done, the answer of its action, as it "
                        + "would have come without `" + Api.PREFER_HEADER + "`, kept for "
                        + ApiTasks.KEPT.toMinutes() + " minutes")
                .addParametersItem(id)
                .responses(new ApiResponses()
                        .addApiResponse("202", new ApiResponse()
                                .description("Still running")
                                .addHeaderObject(ApiTiming.SERVER_TIMING_HEADER, TOTAL_TIMING)
                                .content(new Content().addMediaType(JSON, new MediaType()
                                        .schema(running.size() == 1 ? running.get(0)
                                                // the same shape, its report the action's: the caller knows which
                                                // action it started
                                                : new Schema<>().anyOf(running)))))
                        .addApiResponse("401", expired)
                        .addApiResponse("404", notFound))
                // the task of a public action is its client's: no token
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .addSecurityItem(new SecurityRequirement());
        var stop = new Operation()
                .operationId("TaskStop")
                .addTagsItem(TASKS_TAG)
                .summary("Says a task is no longer wanted")
                .description("Its action is told it is no longer wanted, and may stop; a task already done is dropped")
                .addParametersItem(id)
                .responses(new ApiResponses()
                        .addApiResponse("204", new ApiResponse()
                                .description("Done; no answer")
                                .addHeaderObject(ApiTiming.SERVER_TIMING_HEADER, TOTAL_TIMING))
                        .addApiResponse("401", expired)
                        .addApiResponse("404", notFound))
                // the task of a public action is its client's: no token
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .addSecurityItem(new SecurityRequirement());
        return new PathItem().get(follow).delete(stop);
    }

    private static Parameter parameterOf(Parameter parameter, ActionParam<?> param) {
        Schema<?> schema = schemaOf(param.type());
        if (param.isMany()) {
            schema = new ArraySchema().items(schema);
            if (param.maxItems() != null) {
                schema.maxItems(param.maxItems());
            }
        }
        if (param.minimum() != null) {
            schema.minimum(new BigDecimal(param.minimum()));
        }
        if (param.maximum() != null) {
            schema.maximum(new BigDecimal(param.maximum()));
        }
        parameter.name(param.name())
                .description(blankToNull(param.doc()))
                .schema(schema);
        return parameter;
    }

    private static Schema<?> schemaOf(ParamType<?> type) {
        return switch (type.schemaType()) {
            case "integer" -> "int64".equals(type.schemaFormat()) ? new IntegerSchema().format("int64")
                    : new IntegerSchema();
            case "number" -> new NumberSchema().format(type.schemaFormat());
            case "boolean" -> new BooleanSchema();
            default -> {
                var schema = new StringSchema();
                type.enumNames().forEach(schema::addEnumItem);
                if (type.schemaPattern() != null) {
                    schema.pattern(type.schemaPattern());
                }
                yield schema;
            }
        };
    }

    /**
     * The failures the action may answer with, by status; within a status, those it declares first, then those the
     * server answers by itself: a refused request when it takes one, no session when it needs one, a copy still being
     * carried out when it is a write that keeps its answer, too many tasks when it may be one ({@link ApiTasks}), and
     * the two any call may meet.
     */
    private static Map<Integer, List<ApiError>> failuresOf(ActionContract<?, ?, ?> contract) {
        var errors = new ArrayList<ApiError>(contract.errors());
        if (!contract.params().isEmpty() || contract.body() != null) {
            addOnce(errors, Api.Error.INVALID_INPUT);
        }
        if (!contract.isPublic()) {
            addOnce(errors, Api.Error.SESSION_EXPIRED);
        }
        if (contract.keepsAnswer()) {
            addOnce(errors, Api.Error.IN_PROGRESS);
        }
        if (contract.progress() != null) {
            addOnce(errors, Api.Error.TOO_MANY_REQUESTS);
        }
        addOnce(errors, Api.Error.UNAVAILABLE);
        addOnce(errors, Api.Error.INTERNAL);
        var byStatus = new TreeMap<Integer, List<ApiError>>();
        for (var error : errors) {
            byStatus.computeIfAbsent(error.status(), status -> new ArrayList<>()).add(error);
        }
        return byStatus;
    }

    private static void addOnce(List<ApiError> errors, ApiError error) {
        if (!errors.contains(error)) {
            errors.add(error);
        }
    }

    /**
     * The bounds a field's {@code @Schema} declares: its {@code minimum} and {@code maximum}, on a number, and its
     * {@code pattern}, on a text.
     */
    private static void bounds(Schema<?> property, io.swagger.v3.oas.annotations.media.Schema described) {
        if (property instanceof StringSchema && blankToNull(described.pattern()) != null) {
            property.pattern(described.pattern());
        }
        if (!(property instanceof IntegerSchema || property instanceof NumberSchema)) {
            return;
        }
        if (blankToNull(described.minimum()) != null) {
            property.minimum(new BigDecimal(described.minimum()));
        }
        if (blankToNull(described.maximum()) != null) {
            property.maximum(new BigDecimal(described.maximum()));
        }
    }

    private static String describe(Collection<ApiError> errors) {
        var text = new StringBuilder();
        for (var error : errors) {
            if (!text.isEmpty()) {
                text.append("\n\n");
            }
            text.append('`').append(error.code()).append("`: ").append(error.message());
        }
        return text.toString();
    }

    // :: Schemas

    private static Schema<?> schemaOf(ApiType type, Map<String, Schema<?>> schemas) {
        if (type.isList()) {
            return new ArraySchema().items(schemaOf(type.element(), schemas));
        }
        return schemaOf((Type) type.raw(), schemas);
    }

    private static Schema<?> schemaOf(Type type, Map<String, Schema<?>> schemas) {
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw
                && Collection.class.isAssignableFrom(raw)) {
            return new ArraySchema().items(schemaOf(parameterized.getActualTypeArguments()[0], schemas));
        }
        if (type == String.class) {
            return new StringSchema();
        }
        if (type == byte[].class) {
            return new StringSchema().format("byte"); // the bytes in Base64, as Codecs.BYTES writes them in JSON
        }
        if (type == Long.class || type == long.class) {
            return new IntegerSchema().format("int64");
        }
        if (type == Integer.class || type == int.class) {
            return new IntegerSchema();
        }
        if (type == Double.class || type == double.class) {
            return new NumberSchema().format("double");
        }
        if (type == Boolean.class || type == boolean.class) {
            return new BooleanSchema();
        }
        if (type == LocalDate.class) {
            return new StringSchema().format("date"); // ISO text, as Codecs.DATE writes it
        }
        if (type == LocalDateTime.class) {
            return new StringSchema().pattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?$")
                    .description("A moment of a day, ISO text with no offset: 2026-12-29T09:30:00");
        }
        if (type == LocalTime.class) {
            return new StringSchema().pattern("^\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?$")
                    .description("A time of day, ISO text: 09:30:00");
        }
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() == SortTerm.class
                && parameterized.getActualTypeArguments()[0] instanceof Class<?> fields && fields.isEnum()) {
            var names = new ArrayList<String>();
            for (var constant : fields.getEnumConstants()) {
                names.add(((Enum<?>) constant).name());
            }
            return new StringSchema().pattern("^(" + String.join("|", names) + ")(:(asc|desc))?$");
        }
        if (type instanceof Class<?> enumType && enumType.isEnum()) {
            var schema = new StringSchema();
            for (var constant : enumType.getEnumConstants()) {
                schema.addEnumItem(((Enum<?>) constant).name());
            }
            return schema;
        }
        if (type instanceof Class<?> record && record.isRecord()) {
            var name = record.getSimpleName();
            if (!schemas.containsKey(name)) {
                var schema = new ObjectSchema();
                schemas.put(name, schema); // before its components, so a type that holds itself ends
                var annotation = record.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
                if (annotation != null) {
                    schema.description(blankToNull(annotation.description()));
                }
                for (var component : record.getRecordComponents()) {
                    var property = schemaOf(component.getGenericType(), schemas);
                    var described = component.getAccessor()
                            .getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
                    if (described == null) {
                        described = component.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
                    }
                    if (described != null && blankToNull(described.description()) != null) {
                        property = property.get$ref() != null
                                ? new Schema<>().addAllOfItem(property).description(described.description())
                                : property.description(described.description());
                    }
                    if (described != null) {
                        bounds(property, described);
                    }
                    var field = component.getAnnotation(JsonField.class);
                    if (field != null && field.nullable()) {
                        // in OpenAPI 3.0 nullable counts only next to a type: a reference is an object over it
                        property = property.getAllOf() != null ? property.type("object").nullable(true)
                                : nullable(property);
                    }
                    var jsonName = field == null || field.name().isBlank() ? component.getName() : field.name();
                    schema.addProperty(jsonName, property);
                    if (field != null && field.required()) {
                        schema.addRequiredItem(jsonName);
                    }
                }
            }
            return new Schema<>().$ref(name);
        }
        throw new IllegalArgumentException("No schema for " + type.getTypeName()
                + ": an action takes and gives text, bytes, numbers, booleans, enums, records and collections of them");
    }

    private static Schema<?> errorBodySchema() {
        return new ObjectSchema()
                .description("A failure: its code (`subject.NAME`), a message, and the values the message speaks of")
                .addRequiredItem("code")
                .addProperty("code", new StringSchema()
                        .description("The failure: its subject and its name, `subject.NAME` (`purchase.INVALID_ITEM`)"))
                .addProperty("message", new StringSchema().description("What went wrong: the failure's own text, or the detail of a refused request"))
                .addProperty("params", new MapSchema()
                        .additionalProperties(new StringSchema())
                        .description("The values the message speaks of, by name (`seconds` to wait, on a 429)"));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

}
