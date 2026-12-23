package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;
import ro.prospero.aidir.data.FacetCount;
import ro.prospero.aidir.data.ToolFilter;

import java.util.List;

import static ro.prospero.aidir.jooq.generated.Tables.TOOL;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_ATTRIBUTE_OPTION;

/**
 * Tools counted by the values of one of their JSONB array columns: the directory sidebar's facets, and the
 * newsletter picker's, which must count the same way or the two would disagree about the same catalogue.
 */
final class ToolFacets {
    private static final String FACET_ALIAS = "expanded_value";
    private static final Field<String> FACET_VALUE = DSL.field(DSL.name(FACET_ALIAS, "value"), String.class);
    private static final String INTEGRATION_ATTRIBUTE = "integration";

    private ToolFacets() {
    }

    static List<FacetCount> counts(DSLContext ctx, Field<JSONB> column, Condition condition) {
        // The column is a JSONB array, so it has to be expanded into rows before it can be grouped.
        // COALESCE keeps tools with an empty column from dropping the row entirely.
        Table<Record> expanded = DSL.table("jsonb_array_elements_text(coalesce({0}, '[]'::jsonb))", column)
                                    .as(FACET_ALIAS, "value");

        return ctx.select(FACET_VALUE, DSL.count())
                  .from(TOOL)
                  .crossJoin(expanded)
                  .where(condition)
                  .groupBy(FACET_VALUE)
                  .orderBy(FACET_VALUE.asc())
                  .fetch(r -> new FacetCount(r.value1(), r.value2()));
    }

    /**
     * A vendor's own integrations are shown on the listing, but only the shared list is offered as a filter,
     * and the trial flag stored among the pricing models has a toggle rather than a row.
     */
    static Condition scoped(ToolFilter filter, Condition condition) {
        return switch (filter) {
            case INTEGRATION -> condition.and(FACET_VALUE.in(
                    DSL.select(TOOL_ATTRIBUTE_OPTION.VALUE)
                       .from(TOOL_ATTRIBUTE_OPTION)
                       .where(TOOL_ATTRIBUTE_OPTION.ATTRIBUTE.eq(INTEGRATION_ATTRIBUTE))));
            case PRICING -> condition.and(FACET_VALUE.ne(ToolPricing.FREE_TRIAL));
            default -> condition;
        };
    }

    static Field<JSONB> column(ToolFilter filter) {
        return switch (filter) {
            case CATEGORY -> TOOL.CATEGORIES;
            case PRICING -> TOOL.PRICING_MODELS;
            case PRICE_RANGE -> TOOL.PRICE_RANGES;
            case PLATFORM -> TOOL.PLATFORMS;
            case TARGET_USER -> TOOL.TARGET_USERS;
            case LANGUAGE -> TOOL.LANGUAGES;
            case AI_TECHNOLOGY -> TOOL.AI_TECHNOLOGIES;
            case DEPLOYMENT -> TOOL.DEPLOYMENTS;
            case INTEGRATION -> TOOL.INTEGRATIONS;
            case INDUSTRY -> TOOL.INDUSTRIES;
        };
    }
}
