package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.JsonbArrays;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.ToolFilter;
import ro.prospero.aidir.jooq.generated.tables.records.ToolRecord;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.TOOL;

/**
 * Directory listings, which can be picked while they are published. The picker filters them by the directory's
 * own facets, counted the directory's way, and by their tags, which are the vendor's own words.
 */
@Component
public class ToolNewsletterSource implements NewsletterContentSource {
    private static final List<ToolFilter> FILTERS = List.of(ToolFilter.CATEGORY,
                                                            ToolFilter.INTEGRATION,
                                                            ToolFilter.PLATFORM,
                                                            ToolFilter.PRICING,
                                                            ToolFilter.TARGET_USER,
                                                            ToolFilter.INDUSTRY);
    private static final String TAG_PARAM = "tag";

    private final ToolService toolService;
    private final List<NewsletterFacet> facets;

    public ToolNewsletterSource(ToolService toolService) {
        this.toolService = toolService;
        List<NewsletterFacet> all = new ArrayList<>();
        for (ToolFilter filter : FILTERS) {
            all.add(new NewsletterFacet(filter.param(),
                                        values -> ToolConditions.containsAny(ToolFacets.column(filter), values),
                                        (ctx, condition) -> ToolFacets.counts(ctx, ToolFacets.column(filter),
                                                                              ToolFacets.scoped(filter, condition))));
        }
        all.add(new NewsletterFacet(TAG_PARAM,
                                    values -> ToolConditions.containsAny(TOOL.TAGS, values),
                                    (ctx, condition) -> ToolFacets.counts(ctx, TOOL.TAGS, condition)));
        this.facets = List.copyOf(all);
    }

    @Override
    public NewsletterContentKind kind() {
        return NewsletterContentKind.TOOL;
    }

    @Override
    public Table<?> table() {
        return TOOL;
    }

    @Override
    public Field<Long> id() {
        return TOOL.ID;
    }

    @Override
    public Field<String> title() {
        return TOOL.NAME;
    }

    @Override
    public Field<OffsetDateTime> date() {
        return TOOL.APPROVED_AT;
    }

    @Override
    public Condition pickable() {
        return TOOL.PUBLISHED.isTrue();
    }

    @Override
    public Condition text(String query) {
        return TOOL.NAME.containsIgnoreCase(query).or(TOOL.SHORT_DESCRIPTION.containsIgnoreCase(query));
    }

    @Override
    public List<NewsletterFacet> facets() {
        return facets;
    }

    @Override
    public Map<Long, NewsletterContentDTO> resolve(DSLContext ctx, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<ToolRecord> rows = ctx.selectFrom(TOOL).where(TOOL.ID.in(ids)).fetch();
        Map<Long, String> logoUrls = toolService.findLogoUrls(rows.stream().map(ToolRecord::getId).toList());
        return rows.stream()
                   .map(row -> new NewsletterContentDTO(NewsletterContentKind.TOOL,
                                                        row.getId(),
                                                        row.getName(),
                                                        row.getShortDescription(),
                                                        logoUrls.get(row.getId()),
                                                        "/tool/" + row.getId(),
                                                        JsonbArrays.readStringArray(row.getCategories()),
                                                        Map.of("tags", JsonbArrays.readStringArray(row.getTags()),
                                                               "integrations", JsonbArrays.readStringArray(row.getIntegrations())),
                                                        row.getApprovedAt(),
                                                        null,
                                                        null,
                                                        row.getPublished()))
                   .collect(Collectors.toMap(NewsletterContentDTO::id, Function.identity()));
    }
}
