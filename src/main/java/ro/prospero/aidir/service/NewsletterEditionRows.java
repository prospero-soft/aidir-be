package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.SortField;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.ArticleBlock;
import ro.prospero.aidir.data.EditorDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterEditionPayload;
import ro.prospero.aidir.data.NewsletterEditionStatus;
import ro.prospero.aidir.data.NewsletterEditionSummaryDTO;
import ro.prospero.aidir.data.NewsletterTargetDTO;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterEditionItemRecord;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterEditionRecord;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static ro.prospero.aidir.jooq.generated.Tables.ACCOUNT;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_EDITION;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_EDITION_COPY;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_EDITION_ITEM;

/**
 * The newsletter edition tables. Every method takes the DSLContext to run on, so callers can use it inside
 * their own transaction.
 */
@Component
public class NewsletterEditionRows {

    public record StoredItem(String section,
                             NewsletterContentKey key,
                             String headlineOverride,
                             String blurbOverride,
                             BigDecimal scoreAtPick) {
    }

    public record StoredCopy(String section, String headingOverride, List<ArticleBlock> body) {
    }

    /** Each section's {@code items} are in their order within it. */
    public record Stored(NewsletterEditionRecord edition, List<StoredItem> items, List<StoredCopy> copy) {

        /** The edition laid out as the composer saves one, every section of the template present. */
        public NewsletterEditionPayload asPayload(List<NewsletterTargetDTO.Section> sections) {
            Map<String, StoredCopy> copyBySection = copy.stream()
                                                        .collect(Collectors.toMap(StoredCopy::section, c -> c));
            List<NewsletterEditionPayload.Section> laidOut =
                    sections.stream()
                            .map(section -> {
                                StoredCopy written = copyBySection.get(section.code());
                                return new NewsletterEditionPayload.Section(
                                        section.code(),
                                        items.stream()
                                             .filter(item -> item.section().equals(section.code()))
                                             .map(item -> new NewsletterEditionPayload.Item(item.key().kind(),
                                                                                            item.key().id(),
                                                                                            item.headlineOverride(),
                                                                                            item.blurbOverride()))
                                             .toList(),
                                        written == null ? null
                                                : new NewsletterEditionPayload.Copy(written.headingOverride(), written.body()));
                            })
                            .toList();
            return new NewsletterEditionPayload(edition.getTitle(), edition.getSubject(), edition.getPreheader(),
                                                edition.getPlannedSendDate(), laidOut);
        }
    }

    public NewsletterEditionRecord find(DSLContext ctx, long editionId) {
        return ctx.selectFrom(NEWSLETTER_EDITION).where(NEWSLETTER_EDITION.ID.eq(editionId)).fetchOne();
    }

    public NewsletterEditionRecord lock(DSLContext tx, long editionId) {
        return tx.selectFrom(NEWSLETTER_EDITION).where(NEWSLETTER_EDITION.ID.eq(editionId)).forUpdate().fetchOne();
    }

    public Stored read(DSLContext ctx, NewsletterEditionRecord edition) {
        List<StoredItem> items =
                ctx.selectFrom(NEWSLETTER_EDITION_ITEM)
                   .where(NEWSLETTER_EDITION_ITEM.EDITION_ID.eq(edition.getId()))
                   .orderBy(NEWSLETTER_EDITION_ITEM.SECTION, NEWSLETTER_EDITION_ITEM.POSITION)
                   .fetch(row -> new StoredItem(row.getSection(),
                                                new NewsletterContentKey(NewsletterContentKind.fromWire(row.getKind()),
                                                                         row.getContentId()),
                                                row.getHeadlineOverride(),
                                                row.getBlurbOverride(),
                                                row.getScoreAtPick()));
        List<StoredCopy> copy =
                ctx.selectFrom(NEWSLETTER_EDITION_COPY)
                   .where(NEWSLETTER_EDITION_COPY.EDITION_ID.eq(edition.getId()))
                   .fetch(row -> new StoredCopy(row.getSection(), row.getHeadingOverride(), ArticleJson.body(row.getBody())));
        return new Stored(edition, items, copy);
    }

    /**
     * Replaces the edition's items and copy with the payload's. Copy with neither a heading nor a body is not
     * kept, so an editorial section left blank reads as unwritten.
     *
     * @param scoreAtPick by content, the composite each item is recorded with
     */
    public void replaceContents(DSLContext tx, NewsletterEditionRecord edition, NewsletterEditionPayload payload,
                                Map<NewsletterContentKey, BigDecimal> scoreAtPick) {
        tx.deleteFrom(NEWSLETTER_EDITION_ITEM).where(NEWSLETTER_EDITION_ITEM.EDITION_ID.eq(edition.getId())).execute();
        tx.deleteFrom(NEWSLETTER_EDITION_COPY).where(NEWSLETTER_EDITION_COPY.EDITION_ID.eq(edition.getId())).execute();

        for (NewsletterEditionPayload.Section section : payload.sections()) {
            List<NewsletterEditionPayload.Item> items = section.items() == null ? List.of() : section.items();
            for (int position = 0; position < items.size(); position++) {
                NewsletterEditionPayload.Item item = items.get(position);
                NewsletterContentKey key = new NewsletterContentKey(item.kind(), item.contentId());
                NewsletterEditionItemRecord row = tx.newRecord(NEWSLETTER_EDITION_ITEM);
                row.setEditionId(edition.getId());
                row.setTarget(edition.getTarget());
                row.setSection(section.code());
                row.setPosition(position);
                switch (key.kind()) {
                    case TOOL -> row.setToolId(key.id());
                    case ARTICLE -> row.setPublishedArticleId(key.id());
                    case DEAL -> row.setDealId(key.id());
                }
                row.setHeadlineOverride(blankToNull(item.headlineOverride()));
                row.setBlurbOverride(blankToNull(item.blurbOverride()));
                row.setScoreAtPick(scoreAtPick.get(key));
                row.store();
            }

            NewsletterEditionPayload.Copy copy = section.copy();
            if (copy != null && (!copy.body().isEmpty() || blankToNull(copy.headingOverride()) != null)) {
                tx.insertInto(NEWSLETTER_EDITION_COPY)
                  .set(NEWSLETTER_EDITION_COPY.EDITION_ID, edition.getId())
                  .set(NEWSLETTER_EDITION_COPY.TARGET, edition.getTarget())
                  .set(NEWSLETTER_EDITION_COPY.SECTION, section.code())
                  .set(NEWSLETTER_EDITION_COPY.HEADING_OVERRIDE, blankToNull(copy.headingOverride()))
                  .set(NEWSLETTER_EDITION_COPY.BODY, ArticleJson.writeBody(copy.body()))
                  .execute();
            }
        }
    }

    public List<NewsletterEditionSummaryDTO> summaries(DSLContext ctx, Condition condition, SortField<?>... order) {
        List<NewsletterEditionRecord> editions = ctx.selectFrom(NEWSLETTER_EDITION).where(condition).orderBy(order).fetch();
        if (editions.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> itemCounts =
                ctx.select(NEWSLETTER_EDITION_ITEM.EDITION_ID, DSL.count())
                   .from(NEWSLETTER_EDITION_ITEM)
                   .where(NEWSLETTER_EDITION_ITEM.EDITION_ID.in(editions.stream().map(NewsletterEditionRecord::getId).toList()))
                   .groupBy(NEWSLETTER_EDITION_ITEM.EDITION_ID)
                   .fetchMap(NEWSLETTER_EDITION_ITEM.EDITION_ID, DSL.count());
        Map<Long, EditorDTO> editors = editors(ctx, editions.stream()
                                                            .flatMap(e -> Stream.of(e.getCreatedBy(), e.getSubmittedBy()))
                                                            .toList());
        return editions.stream()
                       .map(edition -> new NewsletterEditionSummaryDTO(edition.getId(),
                                                                       edition.getTarget(),
                                                                       NewsletterEditionStatus.fromWire(edition.getStatus()),
                                                                       edition.getTitle(),
                                                                       edition.getSubject(),
                                                                       edition.getPlannedSendDate(),
                                                                       edition.getIssueNumber(),
                                                                       itemCounts.getOrDefault(edition.getId(), 0),
                                                                       editors.get(edition.getCreatedBy()),
                                                                       edition.getSubmittedBy() == null ? null
                                                                               : editors.get(edition.getSubmittedBy()),
                                                                       edition.getUpdatedAt(),
                                                                       edition.getSubmittedAt(),
                                                                       edition.getSentAt()))
                       .toList();
    }

    /** The open editions of the target other than {@code editionId} that list each of {@code keys}, by title. */
    public Map<NewsletterContentKey, List<String>> plannedElsewhere(DSLContext ctx, String target, long editionId,
                                                                    Collection<NewsletterContentKey> keys) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<NewsletterContentKind, List<Long>> idsByKind =
                keys.stream().collect(Collectors.groupingBy(NewsletterContentKey::kind,
                                                            Collectors.mapping(NewsletterContentKey::id, Collectors.toList())));
        Condition anyOf = DSL.or(idsByKind.entrySet().stream()
                                          .map(entry -> NEWSLETTER_EDITION_ITEM.KIND.eq(entry.getKey().wire())
                                                                                    .and(NEWSLETTER_EDITION_ITEM.CONTENT_ID.in(entry.getValue())))
                                          .toList());
        return ctx.select(NEWSLETTER_EDITION_ITEM.KIND, NEWSLETTER_EDITION_ITEM.CONTENT_ID, NEWSLETTER_EDITION.TITLE)
                  .from(NEWSLETTER_EDITION_ITEM)
                  .join(NEWSLETTER_EDITION).on(NEWSLETTER_EDITION.ID.eq(NEWSLETTER_EDITION_ITEM.EDITION_ID))
                  .where(NEWSLETTER_EDITION.TARGET.eq(target))
                  .and(NEWSLETTER_EDITION.STATUS.ne(NewsletterEditionStatus.SENT.wire()))
                  .and(NEWSLETTER_EDITION.ID.ne(editionId))
                  .and(anyOf)
                  .orderBy(NEWSLETTER_EDITION.ID)
                  .fetch()
                  .stream()
                  .collect(Collectors.groupingBy(row -> new NewsletterContentKey(NewsletterContentKind.fromWire(row.value1()),
                                                                                 row.value2()),
                                                 Collectors.mapping(row -> row.value3(), Collectors.toList())));
    }

    /** The next issue number of the target: one past the highest sent. */
    public int nextIssueNumber(DSLContext tx, String target) {
        Integer highest = tx.select(DSL.max(NEWSLETTER_EDITION.ISSUE_NUMBER))
                            .from(NEWSLETTER_EDITION)
                            .where(NEWSLETTER_EDITION.TARGET.eq(target))
                            .fetchOne(0, Integer.class);
        return highest == null ? 1 : highest + 1;
    }

    public Map<Long, EditorDTO> editors(DSLContext ctx, Collection<Long> accountIds) {
        List<Long> ids = accountIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return ctx.select(ACCOUNT.ID, ACCOUNT.DISPLAY_NAME, ACCOUNT.EMAIL)
                  .from(ACCOUNT)
                  .where(ACCOUNT.ID.in(ids))
                  .fetchMap(ACCOUNT.ID, row -> new EditorDTO(row.value1(), row.value2(), row.value3()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
