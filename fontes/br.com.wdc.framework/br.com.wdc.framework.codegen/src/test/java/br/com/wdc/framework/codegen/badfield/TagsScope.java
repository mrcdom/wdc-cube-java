package br.com.wdc.framework.codegen.badfield;

import java.util.List;

import br.com.wdc.framework.cube.FieldProp;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Scope;

/** A form field of a list, which the generator refuses. */
public class TagsScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e004";

    /** The tags, as a list. */
    public final FieldProp<List<String>> tags = field(FormParam.of("tags", v -> List.of(String.valueOf(v))), List.of());
}
