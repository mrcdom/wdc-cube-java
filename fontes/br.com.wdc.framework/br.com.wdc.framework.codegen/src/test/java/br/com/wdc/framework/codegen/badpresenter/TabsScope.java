package br.com.wdc.framework.codegen.badpresenter;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.cube.PresenterBase;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/** A prop that holds presenters, inside a map of lists. */
public class TabsScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e006";

    /** A tab. */
    public interface Tab extends PresenterBase {
    }

    /** The live tabs. */
    public final Prop<Map<String, List<Tab>>> tabs = prop("tabs", Map.of());
}
