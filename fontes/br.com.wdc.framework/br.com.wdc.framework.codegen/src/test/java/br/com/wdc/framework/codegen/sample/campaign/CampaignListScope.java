package br.com.wdc.framework.codegen.sample.campaign;

import java.util.List;

import br.com.wdc.framework.commons.lang.SortTerm;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/** The campaigns' list, ordered by terms. */
public class CampaignListScope extends Scope {

    public static final String CLASS_ID = "c0ffee00e002";

    /** The order shown. */
    public final Prop<List<SortTerm<CampaignSort>>> sort = prop("sort", List.of());

    /** The first term alone, as a header shows it. */
    public final Prop<SortTerm<CampaignSort>> first = prop("first");

    /** Orders the list by the terms, from the first page. */
    public final EventOf<List<SortTerm<CampaignSort>>> onSort = eventOf(1, FormParam.asSort("p.sort",
            CampaignSort.class));
}
