package br.com.wdc.framework.codegen.sample.campaign;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.FieldProp;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.MarkedField;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/** A campaign's form: its fields, written as the user types. */
public class CampaignFormScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e003";

    /** The campaign's name, read when it is saved. */
    public final MarkedField<String, CampaignNote> name = markedField(FormParam.asString("name"), "");

    /** The budget, which the total follows as it is typed. */
    public final FieldProp<Integer> budget = liveField(2, FormParam.asInt("budget"), null);

    /** Its status. */
    public final FieldProp<CampaignStatus> status = field(FormParam.asEnum("status", CampaignStatus.class), null);

    /** The day it starts, read when it is saved. */
    public final FieldProp<LocalDate> startsOn = field(FormParam.asDate("startsOn"), null);

    /** When it was made. */
    public final Prop<LocalDateTime> madeAt = prop("madeAt");

    /** The time of day its messages go out. */
    public final Prop<LocalTime> sendsAt = prop("sendsAt");

    /** Saves the campaign. */
    public final Event onSave = event(1);

    /** Moves the campaign to a day. */
    public final EventOf<LocalDate> onMoveTo = eventOf(3, FormParam.asDate("p.day"));
}
