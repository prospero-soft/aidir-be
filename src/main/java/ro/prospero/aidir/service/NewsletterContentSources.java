package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.FacetCount;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterSourceQuery;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Every {@link NewsletterContentSource}, by the kind it reads, and the picker's query over any of them. */
@Component
public class NewsletterContentSources {
    private final Map<NewsletterContentKind, NewsletterContentSource> byKind = new EnumMap<>(NewsletterContentKind.class);

    public NewsletterContentSources(List<NewsletterContentSource> sources) {
        sources.forEach(source -> byKind.put(source.kind(), source));
        for (NewsletterContentKind kind : NewsletterContentKind.values()) {
            if (!byKind.containsKey(kind)) {
                throw new IllegalStateException("No newsletter content source reads " + kind.wire());
            }
        }
    }

    /** {@code facets} are by parameter name, every facet of the kind present. */
    public record Result(List<NewsletterContentDTO> items, long total, Map<String, List<FacetCount>> facets) {
    }

    public NewsletterContentSource of(NewsletterContentKind kind) {
        return byKind.get(kind);
    }

    /**
     * One page of the content of the query's kind that can be picked. Each facet is counted against every other
     * active filter but not its own, as the directory counts its sidebar, so picking a value never shows (0)
     * beside the values left unpicked.
     *
     * @param exclusions conditions on the content's id that the caller adds, such as leaving out a library
     */
    public Result search(DSLContext ctx, NewsletterSourceQuery query, Function<Field<Long>, Condition> exclusions) {
        NewsletterContentSource source = byKind.get(query.kind());
        Condition base = source.pickable().and(source.extra(query)).and(exclusions.apply(source.id()));
        if (query.query() != null) {
            base = base.and(source.text(query.query()));
        }
        if (query.newWithinDays() != null) {
            base = base.and(source.date().ge(OffsetDateTime.now().minusDays(query.newWithinDays())));
        }

        Map<String, Condition> selected = new LinkedHashMap<>();
        for (NewsletterFacet facet : source.facets()) {
            List<String> values = query.selected(facet.param());
            if (!values.isEmpty()) {
                selected.put(facet.param(), facet.filter().apply(values));
            }
        }
        Condition all = selected.values().stream().reduce(base, Condition::and);

        long total = ctx.fetchCount(source.table(), all);
        List<Long> ids = ctx.select(source.id())
                            .from(source.table())
                            .where(all)
                            .orderBy(ordering(source, query))
                            .offset(query.offset())
                            .limit(query.size())
                            .fetch(source.id());
        Map<Long, NewsletterContentDTO> resolved = source.resolve(ctx, ids);

        Map<String, List<FacetCount>> facets = new LinkedHashMap<>();
        for (NewsletterFacet facet : source.facets()) {
            Condition others = selected.entrySet().stream()
                                       .filter(entry -> !entry.getKey().equals(facet.param()))
                                       .map(Map.Entry::getValue)
                                       .reduce(base, Condition::and);
            facets.put(facet.param(), facet.counts().apply(ctx, others));
        }
        return new Result(ids.stream().map(resolved::get).filter(Objects::nonNull).toList(), total, facets);
    }

    /** True of the rows whose content, of whichever kind {@code kind} names, contains {@code query}. */
    public Condition matching(Field<String> kind, Field<Long> contentId, String query) {
        return DSL.or(byKind.values().stream()
                            .map(source -> kind.eq(source.kind().wire())
                                               .and(contentId.in(DSL.select(source.id())
                                                                    .from(source.table())
                                                                    .where(source.text(query)))))
                            .toList());
    }

    /** One query per kind among {@code keys}. Content that no longer exists is missing from the map. */
    public Map<NewsletterContentKey, NewsletterContentDTO> resolve(DSLContext ctx, Collection<NewsletterContentKey> keys) {
        Map<NewsletterContentKind, List<Long>> idsByKind =
                keys.stream().collect(Collectors.groupingBy(NewsletterContentKey::kind,
                                                            Collectors.mapping(NewsletterContentKey::id, Collectors.toList())));
        Map<NewsletterContentKey, NewsletterContentDTO> resolved = new HashMap<>();
        idsByKind.forEach((kind, ids) -> byKind.get(kind).resolve(ctx, ids)
                                               .forEach((id, dto) -> resolved.put(new NewsletterContentKey(kind, id), dto)));
        return resolved;
    }

    /** Every order ends on the id, so two items with the same date or title never swap places between pages. */
    private static OrderField<?>[] ordering(NewsletterContentSource source, NewsletterSourceQuery query) {
        return switch (query.sort()) {
            case NEWEST -> new OrderField<?>[]{source.date().desc().nullsLast(), source.id().desc()};
            case OLDEST -> new OrderField<?>[]{source.date().asc().nullsLast(), source.id().asc()};
            case TITLE -> new OrderField<?>[]{DSL.lower(source.title()).asc(), source.id().asc()};
        };
    }
}
