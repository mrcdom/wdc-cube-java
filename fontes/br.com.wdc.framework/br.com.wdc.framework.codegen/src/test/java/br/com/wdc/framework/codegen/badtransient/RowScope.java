package br.com.wdc.framework.codegen.badtransient;

import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/** A prop declared transient, which would go to the client all the same. */
public class RowScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e007";

    /** The row. */
    public final transient Prop<String> row = prop("row");
}
