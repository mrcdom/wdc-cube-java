package br.com.wdc.framework.codegen.sample.campaign;

import java.util.List;

import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/** A campaign's screen, with its status in each place the contract meets an enum. */
public class CampaignScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e001";

    /** The status shown. */
    public final Prop<CampaignStatus> status = prop("status");

    public final Prop<List<CampaignStatus>> offered = prop("offered");

    public final Prop<Line> line = prop("line");

    /** Shows only the campaigns of a status; none is every one. */
    public final EventOf<CampaignStatus> onFilter = eventOf(1, FormParam.asEnum("p.status", CampaignStatus.class));

    /** @param status where it is */
    public record Line(CampaignStatus status, String name) {
    }
}
