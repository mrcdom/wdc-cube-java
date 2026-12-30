package br.com.wdc.framework.jooq;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;

import br.com.wdc.framework.domain.criteria.Words;
import br.com.wdc.framework.migration.Migration;
import br.com.wdc.framework.migration.Migration.Step;

/**
 * The database's side of folded text and of words ({@link Words}): the functions behind {@code TextCriterion.flike},
 * {@code containingFolded}, {@code startingWithFolded} and {@code matchingWords}, and the indexes that answer them.
 *
 * <p>
 * An application lists {@link #migration} in its migrations before any index that uses the functions, and then the
 * indexes of its own columns ({@link #foldIndex}, {@link #wordsIndex}) as steps of its own migrations.
 * </p>
 *
 * <p>
 * <b>PostgreSQL</b> gets three SQL functions written from the rule of {@link Words}, the classes of marks and of word
 * characters generated from the same regular expressions:
 * </p>
 * <ul>
 * <li>{@code wdc_fold(text) → text}: the text without accents and in lower case, what the folded patterns compare;</li>
 * <li>{@code wdc_words(text) → tsvector}: the words of a text, by the rule of {@link Words#split};</li>
 * <li>{@code wdc_words_query(text) → tsquery}: the same words, each one as a prefix, all required.</li>
 * </ul>
 * <p>
 * They are created in the first schema of the {@code search_path}, and the translation calls them unqualified, so the
 * session finds them through the same path. Inside, every name is qualified: since PostgreSQL 17 an index build runs
 * its expressions with a {@code search_path} of {@code pg_catalog} alone. They are {@code IMMUTABLE}, so they can
 * index, and the planner inlines them, in the query and in the index alike. It needs PostgreSQL 18 or later (the
 * collation {@code pg_unicode_fast}, the full lower case of Unicode whatever the column's collation) and a database in
 * UTF8 ({@code normalize}); the trigram index needs the extension {@code pg_trgm}. One difference with the rule: a word
 * of 512 characters or more (a hash, a base64 with no separator) is neither indexed nor asked for, since a lexeme takes
 * at most 2047 bytes.
 * </p>
 * <p>
 * The functions are written once, by the JVM that runs the migration, and an index keeps what they gave. A later
 * version of the rule, or a JVM whose Unicode tables differ, folds some text in another way than the database does.
 * The remedy is a new step of the application's migrations that writes the functions again
 * ({@link #functionsDdl}, made of {@code CREATE OR REPLACE}) and rebuilds the indexes over them ({@code REINDEX}).
 * </p>
 *
 * <p>
 * <b>H2</b> gets {@code wdc_fold} and {@code wdc_words_match} as aliases of {@link Words#fold} and
 * {@link Words#matchesText}: the rule itself. It has no index of either.
 * </p>
 */
public final class FoldedText {

    /**
     * The words of this many characters or more are left out of {@code wdc_words} and {@code wdc_words_query}, as
     * {@link Words#split} leaves them out: {@link Words#MAX_WORD}.
     */
    private static final int MAX_WORD = Words.MAX_WORD;

    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private static volatile String functionsDdl;

    private FoldedText() {
        // NOOP
    }

    /**
     * The functions, recorded as {@code FoldedText.step01_functions}, and on PostgreSQL the extension {@code pg_trgm}
     * in {@code public}, {@code FoldedText.step02_trigram}.
     */
    public static Migration migration(DSLContext dsl) {
        return migration(dsl, "public");
    }

    /** {@link #migration(DSLContext)}, the extension {@code pg_trgm} in the schema given. */
    public static Migration migration(DSLContext dsl, String trigramSchema) {
        requireName(trigramSchema, "schema");
        return new Migration() {
            @Override
            public String name() {
                return "FoldedText";
            }

            @Override
            public List<Step> steps() {
                return List.of(
                        Migration.step("step01_functions", () -> createFunctions(dsl)),
                        Migration.step("step02_trigram", () -> {
                            if (isPostgres(dsl)) {
                                dsl.execute(trigramDdl(trigramSchema));
                            }
                        }));
            }
        };
    }

    /**
     * The step that makes the index answering the folded patterns on a column (the condition
     * {@code wdc_fold(column) LIKE wdc_fold(?)}): on PostgreSQL a trigram index of the folded text, with
     * {@code pg_trgm} in {@code public}; elsewhere nothing. A pattern narrows the rows by its runs of three characters
     * or more: with less, or on a small table, the planner reads the table, and the answer is the same.
     */
    public static Step foldIndex(DSLContext dsl, String index, String table, String column) {
        return foldIndex(dsl, index, table, column, "public");
    }

    /** {@link #foldIndex(DSLContext, String, String, String)}, with {@code pg_trgm} in the schema given. */
    public static Step foldIndex(DSLContext dsl, String index, String table, String column, String trigramSchema) {
        var ddl = foldIndexDdl(index, table, column, trigramSchema);
        return Migration.step(index, () -> {
            if (isPostgres(dsl)) {
                dsl.execute(ddl);
            }
        });
    }

    /**
     * The step that makes the index answering {@code matchingWords} on a column: on PostgreSQL a GIN index of
     * {@code wdc_words(column)}; elsewhere nothing. Without it the search still answers right, reading every row.
     */
    public static Step wordsIndex(DSLContext dsl, String index, String table, String column) {
        var ddl = wordsIndexDdl(index, table, column);
        return Migration.step(index, () -> {
            if (isPostgres(dsl)) {
                dsl.execute(ddl);
            }
        });
    }

    // :: The DDL

    /**
     * The PostgreSQL functions {@code wdc_fold}, {@code wdc_words} and {@code wdc_words_query}. The text is built on the
     * first call, from about a million code points: some tens of milliseconds, once.
     */
    public static String functionsDdl() {
        var ddl = functionsDdl;
        if (ddl == null) {
            var prefix = escapedText("'\\&':*"); // each word quoted, as a prefix
            ddl = "CREATE OR REPLACE FUNCTION wdc_fold(t text) RETURNS text\n"
                    + "    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT\n"
                    + "    AS $$ SELECT " + foldSql("t") + " $$;\n"
                    + "CREATE OR REPLACE FUNCTION wdc_words(t text) RETURNS tsvector\n"
                    + "    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT\n"
                    + "    AS $$ SELECT (" + wordsSql("t") + ")::pg_catalog.tsvector $$;\n"
                    + "CREATE OR REPLACE FUNCTION wdc_words_query(t text) RETURNS tsquery\n"
                    + "    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT\n"
                    + "    AS $$ SELECT pg_catalog.replace(pg_catalog.regexp_replace(" + wordsSql("t")
                    + ", '[^ ]+', " + prefix + ", 'g'), ' ', ' & ')::pg_catalog.tsquery $$;\n";
            functionsDdl = ddl;
        }
        return ddl;
    }

    /** The extension {@code pg_trgm}, in the schema given. */
    public static String trigramDdl(String schema) {
        return "CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA " + requireName(schema, "schema") + ";\n";
    }

    /** {@code CREATE INDEX … USING gin (wdc_fold(column) <schema>.gin_trgm_ops)}. */
    public static String foldIndexDdl(String index, String table, String column, String trigramSchema) {
        return "CREATE INDEX IF NOT EXISTS " + requireName(index, "index") + " ON " + requireName(table, "table")
                + " USING gin (wdc_fold(" + requireName(column, "column") + ") "
                + requireName(trigramSchema, "schema") + ".gin_trgm_ops);";
    }

    /** {@code CREATE INDEX … USING gin (wdc_words(column))}. */
    public static String wordsIndexDdl(String index, String table, String column) {
        return "CREATE INDEX IF NOT EXISTS " + requireName(index, "index") + " ON " + requireName(table, "table")
                + " USING gin (wdc_words(" + requireName(column, "column") + "));";
    }

    // :: Internals

    private static void createFunctions(DSLContext dsl) {
        if (isPostgres(dsl)) {
            dsl.execute(functionsDdl());
        } else if (dsl.family() == SQLDialect.H2) {
            var words = Words.class.getName();
            dsl.execute("CREATE ALIAS IF NOT EXISTS wdc_fold DETERMINISTIC FOR '" + words + ".fold'");
            dsl.execute("CREATE ALIAS IF NOT EXISTS wdc_words_match DETERMINISTIC FOR '" + words + ".matchesText'");
        } else {
            throw new UnsupportedOperationException("folded text has no functions for " + dsl.dialect());
        }
    }

    private static boolean isPostgres(DSLContext dsl) {
        return dsl.family() == SQLDialect.POSTGRES;
    }

    /**
     * {@link Words#fold} in SQL, over the expression {@code arg}: the canonical decomposition, the marks removed, the
     * lower case, then the letters of {@link Words#FOLDS} (one {@code translate} for those that become one letter, a
     * {@code replace} for each of the others). The rule folds the letters before the lower case; here the lower case
     * comes first, so that only the lower-case letters of {@code FOLDS} are looked for, with the same result (the lower
     * case of each upper-case letter of {@code FOLDS} is one of them).
     */
    private static String foldSql(String arg) {
        var single = new ArrayList<Map.Entry<String, String>>();
        var multi = new ArrayList<Map.Entry<String, String>>();
        for (var e : Words.FOLDS.entrySet()) {
            if (!e.getKey()
                    .equals(e.getKey()
                            .toLowerCase(java.util.Locale.ROOT))) {
                continue;
            }
            (e.getValue()
                    .length() == 1 ? single : multi).add(e);
        }
        var decomposed = "pg_catalog.normalize(" + arg + ", 'NFD')";
        var unmarked = "pg_catalog.regexp_replace(" + decomposed + ", " + escapedText("[" + codePoints(Words.MARK) + "]")
                + ", '', 'g')";
        var lowered = "pg_catalog.lower(" + unmarked + " COLLATE pg_catalog.pg_unicode_fast)";
        var from = new StringBuilder();
        var to = new StringBuilder();
        for (var e : single) {
            from.append(e.getKey());
            to.append(e.getValue());
        }
        var acc = "pg_catalog.translate(" + lowered + ", " + text(from.toString()) + ", " + text(to.toString()) + ")";
        for (var e : multi) {
            acc = "pg_catalog.replace(" + acc + ", " + text(e.getKey()) + ", " + text(e.getValue()) + ")";
        }
        return acc;
    }

    /**
     * The words of the folded text {@code arg}, separated by one space, with none at either end, and none of
     * {@link #MAX_WORD} characters or more.
     */
    private static String wordsSql(String arg) {
        var notAWord = "[^" + codePoints(Words.WORD_CHARACTER) + "]+";
        var cut = "pg_catalog.regexp_replace(" + foldSql(arg) + ", " + escapedText(notAWord) + ", ' ', 'g')";
        // a word of MAX_WORD characters or more, with the space before it (a bound of PostgreSQL's regular
        // expressions is at most 255)
        var longWord = "(?:^| )(?:[^ ]{" + (MAX_WORD / 4) + "}){4}[^ ]*";
        return "pg_catalog.btrim(pg_catalog.regexp_replace(" + cut + ", " + escapedText(longWord) + ", '', 'g'))";
    }

    /**
     * The code points the pattern accepts, as the ranges of a bracket expression ({@code ̀-ͯ…}), from the
     * Java rule itself.
     */
    private static String codePoints(Pattern accepts) {
        var out = new StringBuilder();
        int from = -1;
        int last = -2;
        var matcher = accepts.matcher("");
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (cp == Character.MIN_SURROGATE) {
                cp = Character.MAX_SURROGATE; // no surrogate is a character of a text
                continue;
            }
            if (!matcher.reset(Character.toString(cp))
                    .matches()) {
                continue;
            }
            if (cp == last + 1) {
                last = cp;
                continue;
            }
            if (from >= 0) {
                range(out, from, last);
            }
            from = cp;
            last = cp;
        }
        if (from >= 0) {
            range(out, from, last);
        }
        return out.toString();
    }

    private static void range(StringBuilder out, int from, int to) {
        out.append(escaped(from));
        if (to != from) {
            out.append('-')
                    .append(escaped(to));
        }
    }

    /** A code point as an escape of PostgreSQL's regular expressions: {@code ́}, {@code \U0001d165}. */
    private static String escaped(int cp) {
        return cp <= 0xffff ? String.format("\\u%04x", cp) : String.format("\\U%08x", cp);
    }

    private static String text(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /** A text with backslashes, the same whatever {@code standard_conforming_strings}. */
    private static String escapedText(String value) {
        return "E'" + value.replace("\\", "\\\\")
                .replace("'", "''") + "'";
    }

    private static String requireName(String name, String what) {
        if (name == null || !NAME.matcher(name)
                .matches()) {
            throw new IllegalArgumentException("not a plain SQL name for the " + what + ": " + name);
        }
        return name;
    }
}
