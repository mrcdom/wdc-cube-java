package br.com.wdc.framework.codegen.sample.campaign;

import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.FieldProp;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Scope;

/** A campaign's form: its fields, written as the user types. */
public class CampaignFormScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e003";

    /** The campaign's name, read when it is saved. */
    public final FieldProp<String> name = field(FormParam.asString("p.name"), "");

    /** The budget, which the total follows as it is typed. */
    public final FieldProp<Integer> budget = liveField(2, FormParam.asInt("p.budget"), null);

    /** Its status. */
    public final FieldProp<CampaignStatus> status = field(FormParam.asEnum("p.status", CampaignStatus.class), null);

    /** Saves the campaign. */
    public final Event onSave = event(1);
}
