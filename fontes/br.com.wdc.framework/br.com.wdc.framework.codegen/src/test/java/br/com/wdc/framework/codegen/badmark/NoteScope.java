package br.com.wdc.framework.codegen.badmark;

import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.MarkedField;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/** A prop named like a field's mark, which the scope refuses when it is made. */
public class NoteScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e005";

    /** The note's title. */
    public final MarkedField<String, String> title = markedField(FormParam.asString("title"), "");

    /** A prop that takes the mark's name. */
    public final Prop<String> titleError = prop("titleError");
}
