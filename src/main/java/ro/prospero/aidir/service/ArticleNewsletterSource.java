package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.FacetCount;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.jooq.generated.tables.records.PublishedArticleRecord;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.PUBLISHED_ARTICLE;
import static ro.prospero.aidir.jooq.generated.Tables.PUBLISHED_ARTICLE_TOPIC;

/** Published news articles, which can be picked once they are public: a brief's can be dated in the future. */
@Component
public class ArticleNewsletterSource implements NewsletterContentSource {
    private static final List<NewsletterFacet> FACETS = List.of(
            new NewsletterFacet("topic", ArticleNewsletterSource::inTopics, ArticleNewsletterSource::topicCounts));

    private final MediaUrls mediaUrls;

    public ArticleNewsletterSource(MediaUrls mediaUrls) {
        this.mediaUrls = mediaUrls;
    }

    @Override
    public NewsletterContentKind kind() {
        return NewsletterContentKind.ARTICLE;
    }

    @Override
    public Table<?> table() {
        return PUBLISHED_ARTICLE;
    }

    @Override
    public Field<Long> id() {
        return PUBLISHED_ARTICLE.ID;
    }

    @Override
    public Field<String> title() {
        return PUBLISHED_ARTICLE.HEADLINE;
    }

    @Override
    public Field<OffsetDateTime> date() {
        return PUBLISHED_ARTICLE.PUBLISHED_AT;
    }

    @Override
    public Condition pickable() {
        return PUBLISHED_ARTICLE.PUBLISHED_AT.le(DSL.currentOffsetDateTime());
    }

    @Override
    public Condition text(String query) {
        return PUBLISHED_ARTICLE.HEADLINE.containsIgnoreCase(query)
                                         .or(PUBLISHED_ARTICLE.EXCERPT.containsIgnoreCase(query));
    }

    @Override
    public List<NewsletterFacet> facets() {
        return FACETS;
    }

    @Override
    public Map<Long, NewsletterContentDTO> resolve(DSLContext ctx, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<PublishedArticleRecord> rows = ctx.selectFrom(PUBLISHED_ARTICLE).where(PUBLISHED_ARTICLE.ID.in(ids)).fetch();
        Map<Long, List<String>> topics =
                ctx.select(PUBLISHED_ARTICLE_TOPIC.PUBLISHED_ARTICLE_ID, PUBLISHED_ARTICLE_TOPIC.TOPIC)
                   .from(PUBLISHED_ARTICLE_TOPIC)
                   .where(PUBLISHED_ARTICLE_TOPIC.PUBLISHED_ARTICLE_ID.in(ids))
                   .orderBy(PUBLISHED_ARTICLE_TOPIC.TOPIC)
                   .fetchGroups(PUBLISHED_ARTICLE_TOPIC.PUBLISHED_ARTICLE_ID, PUBLISHED_ARTICLE_TOPIC.TOPIC);
        OffsetDateTime now = OffsetDateTime.now();
        return rows.stream()
                   .map(row -> new NewsletterContentDTO(NewsletterContentKind.ARTICLE,
                                                        row.getId(),
                                                        row.getHeadline(),
                                                        row.getExcerpt(),
                                                        row.getFeaturedImagePath() == null
                                                                ? null : mediaUrls.publicUrl(row.getFeaturedImagePath()),
                                                        "/news/" + row.getSlug(),
                                                        topics.getOrDefault(row.getId(), List.of()),
                                                        Map.of(),
                                                        row.getPublishedAt(),
                                                        null,
                                                        null,
                                                        !row.getPublishedAt().isAfter(now)))
                   .collect(Collectors.toMap(NewsletterContentDTO::id, Function.identity()));
    }

    private static Condition inTopics(List<String> topics) {
        return PUBLISHED_ARTICLE.ID.in(DSL.select(PUBLISHED_ARTICLE_TOPIC.PUBLISHED_ARTICLE_ID)
                                          .from(PUBLISHED_ARTICLE_TOPIC)
                                          .where(PUBLISHED_ARTICLE_TOPIC.TOPIC.in(topics)));
    }

    private static List<FacetCount> topicCounts(DSLContext ctx, Condition condition) {
        return ctx.select(PUBLISHED_ARTICLE_TOPIC.TOPIC, DSL.count())
                  .from(PUBLISHED_ARTICLE)
                  .join(PUBLISHED_ARTICLE_TOPIC).on(PUBLISHED_ARTICLE_TOPIC.PUBLISHED_ARTICLE_ID.eq(PUBLISHED_ARTICLE.ID))
                  .where(condition)
                  .groupBy(PUBLISHED_ARTICLE_TOPIC.TOPIC)
                  .orderBy(PUBLISHED_ARTICLE_TOPIC.TOPIC)
                  .fetch(r -> new FacetCount(r.value1(), r.value2()));
    }
}
