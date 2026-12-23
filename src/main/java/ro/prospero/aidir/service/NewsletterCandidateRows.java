package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterCandidateDTO;
import ro.prospero.aidir.data.NewsletterCandidatePage;
import ro.prospero.aidir.data.NewsletterCandidateQuery;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterFeatureDTO;
import ro.prospero.aidir.data.NewsletterFeatureScope;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterCandidateRecord;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterContentFeatureRecord;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.ACCOUNT;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_CANDIDATE;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_CANDIDATE_SCORE;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_CONTENT_FEATURE;

/**
 * The newsletter libraries, and when their content went out. Every method takes the DSLContext to run on, so
 * callers can use it inside their own transaction.
 */
@Component
public class NewsletterCandidateRows {
    private final NewsletterContentSources sources;

    public NewsletterCandidateRows(NewsletterContentSources sources) {
        this.sources = sources;
    }

    /** {@code anyTarget} sums the editions of every target, the library's own included. */
    public record Features(NewsletterFeatureDTO inTarget, NewsletterFeatureDTO anyTarget) {
        static final Features NONE = new Features(NewsletterFeatureDTO.NONE, NewsletterFeatureDTO.NONE);
    }

    public NewsletterCandidatePage page(DSLContext ctx, String target, NewsletterCandidateQuery query) {
        Table<?> feature = featureTable(target, query.scope());
        Field<String> featureKind = feature.field(NEWSLETTER_CONTENT_FEATURE.KIND.getName(), String.class);
        Field<Long> featureContent = feature.field(NEWSLETTER_CONTENT_FEATURE.CONTENT_ID.getName(), Long.class);
        Field<OffsetDateTime> lastFeatured =
                feature.field(NEWSLETTER_CONTENT_FEATURE.LAST_FEATURED_AT.getName(), OffsetDateTime.class);
        Field<Long> featured = feature.field(NEWSLETTER_CONTENT_FEATURE.FEATURED_COUNT.getName(), Long.class);
        Field<Long> planned = feature.field(NEWSLETTER_CONTENT_FEATURE.PLANNED_COUNT.getName(), Long.class);

        List<Condition> conditions = new ArrayList<>();
        conditions.add(NEWSLETTER_CANDIDATE.TARGET.eq(target));
        if (query.kind() != null) {
            conditions.add(NEWSLETTER_CANDIDATE.KIND.eq(query.kind().wire()));
        }
        if (query.query() != null) {
            conditions.add(sources.matching(NEWSLETTER_CANDIDATE.KIND, NEWSLETTER_CANDIDATE.CONTENT_ID, query.query()));
        }
        switch (query.featured()) {
            case NEVER -> conditions.add(featured.isNull().or(featured.eq(0L)));
            case FEATURED -> conditions.add(featured.gt(0L));
            case ANY -> {
            }
        }
        if (query.restDays() != null) {
            conditions.add(lastFeatured.isNull().or(lastFeatured.lt(OffsetDateTime.now().minusDays(query.restDays()))));
        }
        if (query.hidePlanned()) {
            conditions.add(planned.isNull().or(planned.eq(0L)));
        }
        if (query.minScore() != null) {
            conditions.add(NEWSLETTER_CANDIDATE.COMPOSITE_SCORE.ge(BigDecimal.valueOf(query.minScore())));
        }
        Condition where = DSL.and(conditions);
        Condition joined = featureKind.eq(NEWSLETTER_CANDIDATE.KIND).and(featureContent.eq(NEWSLETTER_CANDIDATE.CONTENT_ID));

        List<SortField<?>> order = switch (query.sort()) {
            case SCORE -> List.of(NEWSLETTER_CANDIDATE.COMPOSITE_SCORE.desc().nullsLast(),
                                  NEWSLETTER_CANDIDATE.ADDED_AT.desc());
            case ADDED -> List.of(NEWSLETTER_CANDIDATE.ADDED_AT.desc());
            case FEATURED -> List.of(lastFeatured.asc().nullsFirst(),
                                     NEWSLETTER_CANDIDATE.COMPOSITE_SCORE.desc().nullsLast());
        };

        List<NewsletterCandidateRecord> rows = ctx.select(NEWSLETTER_CANDIDATE.fields())
                                                  .from(NEWSLETTER_CANDIDATE)
                                                  .leftJoin(feature).on(joined)
                                                  .where(where)
                                                  .orderBy(order)
                                                  .offset(query.offset())
                                                  .limit(query.size())
                                                  .fetchInto(NEWSLETTER_CANDIDATE);
        long total = ctx.fetchCount(ctx.select(NEWSLETTER_CANDIDATE.ID)
                                       .from(NEWSLETTER_CANDIDATE)
                                       .leftJoin(feature).on(joined)
                                       .where(where));
        return new NewsletterCandidatePage(toDtos(ctx, target, rows), total, query.page(), query.size());
    }

    public List<NewsletterCandidateDTO> toDtos(DSLContext ctx, String target, List<NewsletterCandidateRecord> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<NewsletterContentKey> keys = rows.stream().map(NewsletterCandidateRows::key).toList();
        Map<NewsletterContentKey, NewsletterContentDTO> content = sources.resolve(ctx, keys);
        Map<NewsletterContentKey, Features> features = features(ctx, target, keys);
        Map<Long, Map<String, Integer>> scores = scores(ctx, rows.stream().map(NewsletterCandidateRecord::getId).toList());
        Map<Long, String> names = ctx.select(ACCOUNT.ID, ACCOUNT.DISPLAY_NAME)
                                     .from(ACCOUNT)
                                     .where(ACCOUNT.ID.in(rows.stream().map(NewsletterCandidateRecord::getAddedBy).toList()))
                                     .fetchMap(ACCOUNT.ID, ACCOUNT.DISPLAY_NAME);

        return rows.stream()
                   .map(row -> {
                       NewsletterContentKey key = key(row);
                       Features feature = features.getOrDefault(key, Features.NONE);
                       return new NewsletterCandidateDTO(row.getId(),
                                                         row.getTarget(),
                                                         content.get(key),
                                                         scores.getOrDefault(row.getId(), Map.of()),
                                                         row.getCompositeScore(),
                                                         row.getNote(),
                                                         feature.inTarget(),
                                                         feature.anyTarget(),
                                                         names.get(row.getAddedBy()),
                                                         row.getAddedAt());
                   })
                   .toList();
    }

    public NewsletterCandidateRecord lock(DSLContext tx, long candidateId) {
        return tx.selectFrom(NEWSLETTER_CANDIDATE).where(NEWSLETTER_CANDIDATE.ID.eq(candidateId)).forUpdate().fetchOne();
    }

    /** The target's library by content, with each candidate's composite, which is null while it is unscored. */
    public Map<NewsletterContentKey, BigDecimal> library(DSLContext ctx, String target) {
        Map<NewsletterContentKey, BigDecimal> library = new HashMap<>();
        ctx.selectFrom(NEWSLETTER_CANDIDATE)
           .where(NEWSLETTER_CANDIDATE.TARGET.eq(target))
           .fetch()
           .forEach(row -> library.put(key(row), row.getCompositeScore()));
        return library;
    }

    /** The candidate ids of those of {@code ids} that are in the target's library. */
    public Map<Long, Long> candidateIds(DSLContext ctx, String target, NewsletterContentKind kind, Collection<Long> ids) {
        return ctx.select(NEWSLETTER_CANDIDATE.CONTENT_ID, NEWSLETTER_CANDIDATE.ID)
                  .from(NEWSLETTER_CANDIDATE)
                  .where(NEWSLETTER_CANDIDATE.TARGET.eq(target))
                  .and(NEWSLETTER_CANDIDATE.KIND.eq(kind.wire()))
                  .and(NEWSLETTER_CANDIDATE.CONTENT_ID.in(ids))
                  .fetchMap(NEWSLETTER_CANDIDATE.CONTENT_ID, NEWSLETTER_CANDIDATE.ID);
    }

    /** Content never used in an edition is missing from the map. */
    public Map<NewsletterContentKey, Features> features(DSLContext ctx, String target, Collection<NewsletterContentKey> keys) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<NewsletterContentKind, List<Long>> idsByKind =
                keys.stream().collect(Collectors.groupingBy(NewsletterContentKey::kind,
                                                            Collectors.mapping(NewsletterContentKey::id, Collectors.toList())));
        Condition anyOf = DSL.or(idsByKind.entrySet().stream()
                                          .map(entry -> NEWSLETTER_CONTENT_FEATURE.KIND.eq(entry.getKey().wire())
                                                                                       .and(NEWSLETTER_CONTENT_FEATURE.CONTENT_ID.in(entry.getValue())))
                                          .toList());

        Map<NewsletterContentKey, List<NewsletterContentFeatureRecord>> rows =
                ctx.selectFrom(NEWSLETTER_CONTENT_FEATURE)
                   .where(anyOf)
                   .fetch()
                   .stream()
                   .collect(Collectors.groupingBy(row -> new NewsletterContentKey(NewsletterContentKind.fromWire(row.getKind()),
                                                                                  row.getContentId())));
        Map<NewsletterContentKey, Features> features = new HashMap<>();
        rows.forEach((key, perTarget) -> {
            NewsletterFeatureDTO inTarget = perTarget.stream()
                                                     .filter(row -> row.getTarget().equals(target))
                                                     .findFirst()
                                                     .map(row -> new NewsletterFeatureDTO(row.getLastFeaturedAt(),
                                                                                          row.getFeaturedCount(),
                                                                                          row.getPlannedCount()))
                                                     .orElse(NewsletterFeatureDTO.NONE);
            OffsetDateTime last = perTarget.stream()
                                           .map(NewsletterContentFeatureRecord::getLastFeaturedAt)
                                           .filter(at -> at != null)
                                           .max(OffsetDateTime::compareTo)
                                           .orElse(null);
            NewsletterFeatureDTO anyTarget =
                    new NewsletterFeatureDTO(last,
                                             perTarget.stream().mapToLong(NewsletterContentFeatureRecord::getFeaturedCount).sum(),
                                             perTarget.stream().mapToLong(NewsletterContentFeatureRecord::getPlannedCount).sum());
            features.put(key, new Features(inTarget, anyTarget));
        });
        return features;
    }

    /** Replaces the candidate's scores with {@code scores}, by dimension code. */
    public void writeScores(DSLContext tx, long candidateId, Map<String, Integer> scores) {
        tx.deleteFrom(NEWSLETTER_CANDIDATE_SCORE).where(NEWSLETTER_CANDIDATE_SCORE.CANDIDATE_ID.eq(candidateId)).execute();
        scores.forEach((dimension, value) -> tx.insertInto(NEWSLETTER_CANDIDATE_SCORE)
                                               .set(NEWSLETTER_CANDIDATE_SCORE.CANDIDATE_ID, candidateId)
                                               .set(NEWSLETTER_CANDIDATE_SCORE.DIMENSION, dimension)
                                               .set(NEWSLETTER_CANDIDATE_SCORE.VALUE, value.shortValue())
                                               .execute());
    }

    public static NewsletterContentKey key(NewsletterCandidateRecord row) {
        return new NewsletterContentKey(NewsletterContentKind.fromWire(row.getKind()), row.getContentId());
    }

    public static void setContent(NewsletterCandidateRecord row, NewsletterContentKey key) {
        switch (key.kind()) {
            case TOOL -> row.setToolId(key.id());
            case ARTICLE -> row.setPublishedArticleId(key.id());
            case DEAL -> row.setDealId(key.id());
        }
    }

    private static Map<Long, Map<String, Integer>> scores(DSLContext ctx, List<Long> candidateIds) {
        Map<Long, Map<String, Integer>> scores = new HashMap<>();
        ctx.selectFrom(NEWSLETTER_CANDIDATE_SCORE)
           .where(NEWSLETTER_CANDIDATE_SCORE.CANDIDATE_ID.in(candidateIds))
           .fetch()
           .forEach(row -> scores.computeIfAbsent(row.getCandidateId(), id -> new HashMap<>())
                                 .put(row.getDimension(), row.getValue().intValue()));
        return scores;
    }

    /**
     * The feature view narrowed to what the library's filters count: the library's own target, or every target summed.
     * Either way it has one row per content item, so joining it keeps one row per candidate.
     */
    private static Table<?> featureTable(String target, NewsletterFeatureScope scope) {
        if (scope == NewsletterFeatureScope.TARGET) {
            return DSL.select(NEWSLETTER_CONTENT_FEATURE.KIND,
                              NEWSLETTER_CONTENT_FEATURE.CONTENT_ID,
                              NEWSLETTER_CONTENT_FEATURE.LAST_FEATURED_AT,
                              NEWSLETTER_CONTENT_FEATURE.FEATURED_COUNT,
                              NEWSLETTER_CONTENT_FEATURE.PLANNED_COUNT)
                      .from(NEWSLETTER_CONTENT_FEATURE)
                      .where(NEWSLETTER_CONTENT_FEATURE.TARGET.eq(target))
                      .asTable("feature");
        }
        return DSL.select(NEWSLETTER_CONTENT_FEATURE.KIND,
                          NEWSLETTER_CONTENT_FEATURE.CONTENT_ID,
                          DSL.max(NEWSLETTER_CONTENT_FEATURE.LAST_FEATURED_AT)
                             .as(NEWSLETTER_CONTENT_FEATURE.LAST_FEATURED_AT.getName()),
                          DSL.sum(NEWSLETTER_CONTENT_FEATURE.FEATURED_COUNT).cast(SQLDataType.BIGINT)
                             .as(NEWSLETTER_CONTENT_FEATURE.FEATURED_COUNT.getName()),
                          DSL.sum(NEWSLETTER_CONTENT_FEATURE.PLANNED_COUNT).cast(SQLDataType.BIGINT)
                             .as(NEWSLETTER_CONTENT_FEATURE.PLANNED_COUNT.getName()))
                  .from(NEWSLETTER_CONTENT_FEATURE)
                  .groupBy(NEWSLETTER_CONTENT_FEATURE.KIND, NEWSLETTER_CONTENT_FEATURE.CONTENT_ID)
                  .asTable("feature");
    }
}
