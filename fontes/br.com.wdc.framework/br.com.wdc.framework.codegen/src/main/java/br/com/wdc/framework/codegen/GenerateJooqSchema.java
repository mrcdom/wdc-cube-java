package br.com.wdc.framework.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.jooq.codegen.GenerationTool;
import org.jooq.meta.jaxb.Configuration;
import org.jooq.meta.jaxb.Database;
import org.jooq.meta.jaxb.ForcedType;
import org.jooq.meta.jaxb.Generate;
import org.jooq.meta.jaxb.Generator;
import org.jooq.meta.jaxb.Target;

import br.com.wdc.framework.commons.log.Log;

/**
 * Generates an application's jOOQ classes from a database: PostgreSQL, the database it runs on, or H2, made in
 * memory for the occasion. The classes hold what the application reads: fields, tables and sequences, without
 * records, keys or indexes, each file starting with {@code // @formatter:off} so the IDE leaves it as jOOQ wrote it.
 * A {@code DATE} column and a {@code TIMESTAMP} without time zone are bound as they are, through the types of
 * {@code br.com.wdc.framework.jooq.Zoneless}, so no value passes through the JVM's zone; a binary column with
 * {@code setBytes}, through {@code br.com.wdc.framework.jooq.Binary}, never as a {@code Blob} made on the connection.
 *
 * <p>
 * The database is reached with a JDBC URL; a {@linkplain Config#withPrepare preparation} runs on the same connection
 * first (making the schema in a scratch database, running the migrations). The driver comes with the application.
 * </p>
 *
 * <pre>
 * GenerateJooqSchema.run(new GenerateJooqSchema.Config(base)
 *         .withJdbc("jdbc:postgresql://localhost:5432/petshop_codegen", "petshop", secret)
 *         .withInputSchema("public")
 *         .withExcludes("EN_MIGRATION_LOG|SQ_MIGRATION_LOG")
 *         .withPrepare(connection -> new PetShopSchema(connection).run())
 *         .withTarget(Path.of("petshop.persistence/src/main/java"), "br.com.wdc.petshop.persistence.scheme"));
 * </pre>
 */
public final class GenerateJooqSchema {

    /*
     * The type names each forced type binds. jOOQ compiles an expression with Pattern.COMMENTS, which reads it ignoring
     * its spaces, so a space in a type's name is written \s. It tries a column's every type name (PostgreSQL's udt_name,
     * timestamp, as well as timestamp without time zone): the long names are checked on their own by
     * GenerateJooqSchemaTypesTest, since the short one would hide a long one the expression misses.
     */

    /** A {@code TIMESTAMP} without time zone, bound as a wall-clock time. */
    static final String WALL_CLOCK_TYPES = "(?i)TIMESTAMP(\\s*\\(\\d+\\))?"
            + "|TIMESTAMP(\\s*\\(\\d+\\))?\\s+WITHOUT\\s+TIME\\s+ZONE";

    /** A {@code DATE}, bound as a day. */
    static final String DAY_TYPES = "(?i)DATE";

    /** A column of bytes, bound with {@code setBytes}. */
    static final String BYTES_TYPES = "(?i)BINARY(\\s*\\(\\d+\\))?"
            + "|VARBINARY(\\s*\\(\\d+\\))?"
            + "|BINARY\\s+VARYING(\\s*\\(\\d+\\))?"
            + "|LONGVARBINARY|BLOB|BINARY\\s+LARGE\\s+OBJECT|BYTEA";

    private static final Log LOG = Log.getLogger(GenerateJooqSchema.class);

    /** What runs on the connection before the classes are generated. */
    @FunctionalInterface
    public interface Preparation {
        void run(Connection connection) throws SQLException;
    }

    /** The database, what of it, and where the classes go, their folder from {@code base}. */
    public static final class Config {

        private final Path base;
        private String url;
        private String user;
        private String password;
        private String database;
        private String inputSchema;
        private String includes = ".*";
        private String excludes = "";
        private Preparation prepare;
        private Path directory;
        private String packageName;

        /** A configuration whose paths are taken from {@code base}. */
        public Config(Path base) {
            this.base = base.toAbsolutePath()
                    .normalize();
        }

        /** The database: {@code jdbc:postgresql:...} or {@code jdbc:h2:...}. */
        public Config withJdbc(String url, String user, String password) {
            this.url = url;
            this.user = user;
            this.password = password;
            return this;
        }

        /** jOOQ's reader of the database; without it, the one of the URL's database. */
        public Config withDatabase(String jooqMetaClass) {
            this.database = jooqMetaClass;
            return this;
        }

        /** The schema read: {@code public} on PostgreSQL, {@code PUBLIC} on H2, unless told another. */
        public Config withInputSchema(String schema) {
            this.inputSchema = schema;
            return this;
        }

        /** The objects generated, a regular expression: all unless told otherwise. */
        public Config withIncludes(String regex) {
            this.includes = regex;
            return this;
        }

        /** The objects left out, a regular expression: the migration log, say. */
        public Config withExcludes(String regex) {
            this.excludes = regex;
            return this;
        }

        /** What runs on the connection first. */
        public Config withPrepare(Preparation prepare) {
            this.prepare = prepare;
            return this;
        }

        /** The source folder and the package of the classes. */
        public Config withTarget(Path directory, String packageName) {
            this.directory = directory;
            this.packageName = packageName;
            return this;
        }

        boolean isPostgres() {
            return url.startsWith("jdbc:postgresql:");
        }

        String database() {
            if (database != null) {
                return database;
            }
            if (isPostgres()) {
                return "org.jooq.meta.postgres.PostgresDatabase";
            }
            if (url.startsWith("jdbc:h2:")) {
                return "org.jooq.meta.h2.H2Database";
            }
            throw new IllegalStateException("No jOOQ reader known for " + url + ": name one with withDatabase");
        }

        String inputSchema() {
            return inputSchema != null ? inputSchema : isPostgres() ? "public" : "PUBLIC";
        }
    }

    private GenerateJooqSchema() {
    }

    /** Prepares the database, generates the classes and marks each file. */
    public static void run(Config config) throws Exception {
        if (config.url == null || config.directory == null) {
            throw new IllegalStateException("The jOOQ classes need a database and a target");
        }
        generate(config, config.base.resolve(config.directory));
    }

    /**
     * Generates the classes into a folder of its own and compares them with the committed ones.
     *
     * @throws AssertionError naming each class that differs, is missing or is left over: run the generator again
     */
    public static void assertFresh(Config config) throws Exception {
        if (config.url == null || config.directory == null) {
            throw new IllegalStateException("The jOOQ classes need a database and a target");
        }
        var scratch = Files.createTempDirectory("jooq-fresh");
        try {
            generate(config, scratch);
            var packagePath = config.packageName.replace('.', '/');
            var generated = filesUnder(scratch.resolve(packagePath));
            var committed = filesUnder(config.base.resolve(config.directory)
                    .resolve(packagePath));
            var stale = new TreeSet<String>();
            for (var entry : generated.entrySet()) {
                var file = committed.get(entry.getKey());
                if (file == null) {
                    stale.add(entry.getKey() + " (missing)");
                } else if (!Files.readString(file)
                        .equals(Files.readString(entry.getValue()))) {
                    stale.add(entry.getKey() + " (stale)");
                }
            }
            for (var name : committed.keySet()) {
                if (!generated.containsKey(name)) {
                    stale.add(name + " (left over)");
                }
            }
            if (!stale.isEmpty()) {
                throw new AssertionError("The jOOQ classes of " + config.packageName + " are not what the schema makes: "
                        + stale + "; run the generator again");
            }
        } finally {
            try (var paths = Files.walk(scratch)) {
                paths.sorted(Comparator.reverseOrder())
                        .forEach(path -> path.toFile()
                                .delete());
            }
        }
    }

    /** The {@code .java} files under {@code dir}, by their path from it. */
    private static Map<String, Path> filesUnder(Path dir) throws IOException {
        var files = new TreeMap<String, Path>();
        if (!Files.isDirectory(dir)) {
            return files;
        }
        try (var paths = Files.walk(dir)) {
            paths.filter(path -> path.toString()
                    .endsWith(".java"))
                    .forEach(path -> files.put(dir.relativize(path)
                            .toString()
                            .replace('\\', '/'), path));
        }
        return files;
    }

    private static void generate(Config config, Path outputDir) throws Exception {
        try (var connection = DriverManager.getConnection(config.url, config.user, config.password)) {
            if (config.prepare != null) {
                LOG.info("Preparing the database");
                config.prepare.run(connection);
            }
            LOG.info("Generating the jOOQ classes of {} into {} ({})", config.inputSchema(), outputDir, config.packageName);
            var tool = new GenerationTool();
            tool.setConnection(connection);
            tool.run(new Configuration()
                    .withGenerator(new Generator()
                            .withDatabase(new Database()
                                    .withName(config.database())
                                    .withInputSchema(config.inputSchema())
                                    .withIncludes(config.includes)
                                    .withExcludes(config.excludes)
                                    // the functions a dialect registers (TO_BASE64 in H2) are SQL's, not the schema's
                                    .withIncludeRoutines(false)
                                    .withIncludeForeignKeys(false)
                                    // a day and a wall-clock time bound with no zone (framework-jooq's Zoneless)
                                    .withForcedTypes(new ForcedType()
                                            .withUserType("java.time.LocalDateTime")
                                            .withBinding("br.com.wdc.framework.jooq.Zoneless.WallClockBinding")
                                            .withIncludeTypes(WALL_CLOCK_TYPES)
                                            // a schema may have none of them
                                            .withIgnoreUnused(true),
                                            new ForcedType()
                                                    .withUserType("java.time.LocalDate")
                                                    .withBinding("br.com.wdc.framework.jooq.Zoneless.DayBinding")
                                                    .withIncludeTypes(DAY_TYPES)
                                                    .withIgnoreUnused(true),
                                            // bytes bound with setBytes, never as a Blob made on the connection
                                            // (framework-jooq's Binary)
                                            new ForcedType()
                                                    .withUserType("byte[]")
                                                    .withBinding("br.com.wdc.framework.jooq.Binary.BytesBinding")
                                                    .withIncludeTypes(BYTES_TYPES)
                                                    .withIgnoreUnused(true)))
                            .withGenerate(new Generate()
                                    .withDeprecated(false)
                                    .withRecords(false)
                                    .withPojos(false)
                                    .withDaos(false)
                                    .withInterfaces(false)
                                    // only the essentials: fields, schema, table name and sequences; no keys or indexes
                                    .withSequences(true)
                                    .withKeys(false)
                                    .withRelations(false)
                                    .withIndexes(false)
                                    .withComments(false)
                                    .withJavadoc(false))
                            .withTarget(new Target()
                                    .withPackageName(config.packageName)
                                    .withDirectory(outputDir.toString()))));
        }
        prependFormatterOff(outputDir, config.packageName);
        LOG.info("Generated the jOOQ classes into {} ({})", outputDir, config.packageName);
    }

    /** Prepends {@code // @formatter:off} to each generated {@code .java}, so the IDE's formatter leaves it. */
    private static void prependFormatterOff(Path outputDir, String packageName) throws IOException {
        var schemaDir = outputDir.resolve(packageName.replace('.', '/'));
        try (var paths = Files.walk(schemaDir)) {
            paths.filter(p -> p.toString()
                    .endsWith(".java"))
                    .forEach(file -> {
                        try {
                            var content = Files.readString(file);
                            if (!content.startsWith("// @formatter:off")) {
                                Files.writeString(file, "// @formatter:off\n" + content);
                            }
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
        }
    }
}
