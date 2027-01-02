package br.com.wdc.framework.codegen.sample.archive;

import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopesProp;

/** An archived campaign: of the simple name of another package's scope, with a row nested in it. */
public class CampaignScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e004";

    public final ScopesProp<EntryRowScope> rows = scopes("rows");

    /** Takes the campaign out of the archive. */
    public final Event onRestore = event(1);

    /** What happened to it. */
    public static class EntryRowScope extends Scope {

        public static final String CLASS_ID = "c0ffee00e005";

        public final Prop<String> text = prop("text");
    }
}
