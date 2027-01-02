package br.com.wdc.framework.codegen.documented;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopesProp;

/** A library's screen; unlike the class ShelfScope, it has braces { in its texts. */
public class LibraryScope extends Scope {

    public static final String CLASS_ID = "c0ffee00d001";

    /** A shelf of the library. */
    public static class ShelfScope extends Scope {

        public static final String CLASS_ID = "c0ffee00d002";

        /** The shelf's title. */
        public final Prop<String> title = prop("title", "}; /** no doc */ {");

        /** The shelf's own note. */
        public final Prop<String> note = prop("note");
    }

    /**
     * The library's title (its name; what the address {@code calls} it),
     * in the user's language.
     */
    public final Prop<String> title = prop("title");

    public final Prop<String> note = prop("note");

    // a comment that ends the line before: note;
    /** The shelves, in order. */
    @Deprecated
    public final ScopesProp<ShelfScope> shelves = scopes("shelves");

    /** How many books each subject has. */
    public final Prop<Map<String, Integer>> books = prop("books", Map.of("title", 1));
    public final Prop<List<String>> subjects = prop("subjects", List.of());

    /** The entry open: {@code a<id>} for a visit, {@code {v<id>}} for a loan; <b>none</b> by {@link Entry#code}. */
    public final Prop<String> open = prop("open");

    /** The colour, {@literal #rrggbb}; remotely {@code {"c": {"rgb": {...}}}}, once. */
    public final Prop<String> color = prop("color");

    public final Prop<Entry> entry = prop("entry");

    /**
     * An entry of the library.
     *
     * @param code its code, {@code b<n>}, as {@link LibraryScope#open}
     *             names it
     * @param title its title
     */
    public record Entry(String code, String title) {
    }

    /** Opens the library. */
    public final Event onOpen = event(1);
}
