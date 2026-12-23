package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.EditorDTO;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterEditionCreateRequest;
import ro.prospero.aidir.data.NewsletterEditionDTO;
import ro.prospero.aidir.data.NewsletterEditionPayload;
import ro.prospero.aidir.data.NewsletterEditionStatus;
import ro.prospero.aidir.data.NewsletterEditionSummaryDTO;
import ro.prospero.aidir.data.NewsletterSectionType;
import ro.prospero.aidir.data.NewsletterTargetDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterEditionRecord;
import ro.prospero.aidir.service.NewsletterEditionTransitions.Action;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_EDITION;

/**
 * Newsletter editions, from the first draft to sent. An editor composes an edition from its target's library into
 * the target's template, then submits it; another editor approves it or sends it back with a note. An approved
 * edition is marked sent by hand until there is something to send it with, which numbers it and keeps the
 * HTML it went out as.
 *
 * <p>Every step locks the edition, so two editors acting on it at once take turns, and the second finds it in
 * whatever state the first left it.
 */
@Service
public class NewsletterEditionService {
    /** How recently content went out in a target before listing it again is worth a warning. */
    static final int RECENTLY_FEATURED_DAYS = 30;

    private final DSLContext dslContext;
    private final NewsletterTargetRows targetRows;
    private final NewsletterCandidateRows candidateRows;
    private final NewsletterEditionRows editionRows;
    private final NewsletterContentSources sources;
    private final NewsletterRenderer renderer;

    public NewsletterEditionService(DSLContext dslContext, NewsletterTargetRows targetRows,
                                    NewsletterCandidateRows candidateRows, NewsletterEditionRows editionRows,
                                    NewsletterContentSources sources, NewsletterRenderer renderer) {
        this.dslContext = dslContext;
        this.targetRows = targetRows;
        this.candidateRows = candidateRows;
        this.editionRows = editionRows;
        this.sources = sources;
        this.renderer = renderer;
    }

    /** Planned editions first by date, the undated before them, then the newest. */
    public List<NewsletterEditionSummaryDTO> list(String target, NewsletterEditionStatus status) {
        Condition condition = DSL.trueCondition();
        if (target != null) {
            condition = condition.and(NEWSLETTER_EDITION.TARGET.eq(target));
        }
        if (status != null) {
            condition = condition.and(NEWSLETTER_EDITION.STATUS.eq(status.wire()));
        }
        return editionRows.summaries(dslContext, condition,
                                     NEWSLETTER_EDITION.PLANNED_SEND_DATE.desc().nullsFirst(),
                                     NEWSLETTER_EDITION.ID.desc());
    }

    /** The editions waiting for a review, the longest waiting first. */
    public List<NewsletterEditionSummaryDTO> reviewQueue() {
        return editionRows.summaries(dslContext,
                                     NEWSLETTER_EDITION.STATUS.eq(NewsletterEditionStatus.IN_REVIEW.wire()),
                                     NEWSLETTER_EDITION.SUBMITTED_AT.asc());
    }

    public NewsletterEditionDTO create(long adminId, NewsletterEditionCreateRequest request) {
        long editionId = dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            targetRows.require(tx, request.target());
            NewsletterEditionRecord edition = tx.newRecord(NEWSLETTER_EDITION);
            edition.setTarget(request.target());
            edition.setTitle(request.title().trim());
            edition.setPlannedSendDate(request.plannedSendDate());
            edition.setCreatedBy(adminId);
            edition.store();
            return edition.getId();
        });
        return get(editionId);
    }

    public NewsletterEditionDTO get(long editionId) {
        NewsletterEditionRecord edition = editionRows.find(dslContext, editionId);
        if (edition == null) {
            throw notFound(editionId);
        }
        return toDto(dslContext, targetRows.require(dslContext, edition.getTarget()), editionRows.read(dslContext, edition));
    }

    /**
     * Replaces the edition with the payload. An item must come from the target's library, unless the edition
     * already listed it: content taken out of the library since stays until the editor removes it. An item keeps
     * the score it was picked at; a new one takes its candidate's composite now.
     */
    public NewsletterEditionDTO save(long editionId, NewsletterEditionPayload payload) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionRecord edition = lock(tx, editionId);
            NewsletterEditionStatus status = NewsletterEditionStatus.fromWire(edition.getStatus());
            if (!status.editable()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                  "Edition " + editionId + " is " + status.wire() + " and cannot be edited");
            }
            NewsletterTargetDTO target = targetRows.require(tx, edition.getTarget());
            NewsletterEditionRows.Stored stored = editionRows.read(tx, edition);
            Map<NewsletterContentKey, BigDecimal> library = candidateRows.library(tx, edition.getTarget());

            Map<NewsletterContentKey, BigDecimal> scoreAtPick = new HashMap<>(library);
            stored.items().forEach(item -> scoreAtPick.put(item.key(), item.scoreAtPick()));
            Set<NewsletterContentKey> allowed = new HashSet<>(scoreAtPick.keySet());

            List<String> violations = NewsletterEditionRules.checkSave(target.sections(), payload, allowed);
            if (!violations.isEmpty()) {
                throw new ApiPayloadValidationException("Validating the edition failed.", violations);
            }

            editionRows.replaceContents(tx, edition, payload, scoreAtPick);
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.TITLE, payload.title().trim())
              .set(NEWSLETTER_EDITION.SUBJECT, blankToNull(payload.subject()))
              .set(NEWSLETTER_EDITION.PREHEADER, blankToNull(payload.preheader()))
              .set(NEWSLETTER_EDITION.PLANNED_SEND_DATE, payload.plannedSendDate())
              .set(NEWSLETTER_EDITION.UPDATED_AT, OffsetDateTime.now())
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
        return get(editionId);
    }

    /** Only an edition that can still be edited can be deleted. */
    public void delete(long editionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionStatus status = NewsletterEditionStatus.fromWire(lock(tx, editionId).getStatus());
            if (!status.editable()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                  "Edition " + editionId + " is " + status.wire() + " and cannot be deleted");
            }
            tx.deleteFrom(NEWSLETTER_EDITION).where(NEWSLETTER_EDITION.ID.eq(editionId)).execute();
        });
    }

    /** Refused while the edition lacks a subject or leaves a required section empty. */
    public void submit(long adminId, long editionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionRecord edition = lock(tx, editionId);
            NewsletterEditionStatus next = step(edition, Action.SUBMIT);
            NewsletterTargetDTO target = targetRows.require(tx, edition.getTarget());
            NewsletterEditionPayload stored = editionRows.read(tx, edition).asPayload(target.sections());

            List<String> violations = NewsletterEditionRules.checkSubmit(target.sections(), stored);
            if (!violations.isEmpty()) {
                throw new ApiPayloadValidationException("The edition is not ready for review.", violations);
            }
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.STATUS, next.wire())
              .set(NEWSLETTER_EDITION.SUBMITTED_BY, adminId)
              .set(NEWSLETTER_EDITION.SUBMITTED_AT, OffsetDateTime.now())
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
    }

    public void withdraw(long editionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionStatus next = step(lock(tx, editionId), Action.WITHDRAW);
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.STATUS, next.wire())
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
    }

    public void approve(long adminId, long editionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionRecord edition = lock(tx, editionId);
            NewsletterEditionStatus next = step(edition, Action.APPROVE);
            requireReviewer(edition, adminId);
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.STATUS, next.wire())
              .set(NEWSLETTER_EDITION.REVIEWED_BY, adminId)
              .set(NEWSLETTER_EDITION.REVIEWED_AT, OffsetDateTime.now())
              .setNull(NEWSLETTER_EDITION.REVIEW_NOTE)
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
    }

    /** The note is what the editor is asked to change; it stays on the edition until it is approved. */
    public void requestChanges(long adminId, long editionId, String note) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionRecord edition = lock(tx, editionId);
            NewsletterEditionStatus next = step(edition, Action.REQUEST_CHANGES);
            requireReviewer(edition, adminId);
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.STATUS, next.wire())
              .set(NEWSLETTER_EDITION.REVIEWED_BY, adminId)
              .set(NEWSLETTER_EDITION.REVIEWED_AT, OffsetDateTime.now())
              .set(NEWSLETTER_EDITION.REVIEW_NOTE, note.trim())
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
    }

    /** An approved edition goes back to draft, and needs a fresh review before it can be sent. */
    public void reopen(long editionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionStatus next = step(lock(tx, editionId), Action.REOPEN);
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.STATUS, next.wire())
              .setNull(NEWSLETTER_EDITION.REVIEWED_BY)
              .setNull(NEWSLETTER_EDITION.REVIEWED_AT)
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
    }

    /**
     * Records that the edition went out. It is numbered after the target's last sent edition, and the HTML it
     * renders to now is kept as what was sent. A second edition of the target marked sent at the same moment
     * collides on the issue number and is refused.
     */
    public void markSent(long adminId, long editionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterEditionRecord edition = lock(tx, editionId);
            NewsletterEditionStatus next = step(edition, Action.MARK_SENT);
            NewsletterTargetDTO target = targetRows.require(tx, edition.getTarget());
            int issueNumber = editionRows.nextIssueNumber(tx, edition.getTarget());
            OffsetDateTime now = OffsetDateTime.now();

            edition.setIssueNumber(issueNumber);
            String html = renderer.render(target, toDto(tx, target, editionRows.read(tx, edition)));
            tx.update(NEWSLETTER_EDITION)
              .set(NEWSLETTER_EDITION.STATUS, next.wire())
              .set(NEWSLETTER_EDITION.SENT_BY, adminId)
              .set(NEWSLETTER_EDITION.SENT_AT, now)
              .set(NEWSLETTER_EDITION.ISSUE_NUMBER, issueNumber)
              .set(NEWSLETTER_EDITION.RENDERED_HTML, html)
              .where(NEWSLETTER_EDITION.ID.eq(editionId))
              .execute();
        });
    }

    /** A sent edition as it went out; any other as it would go out now. */
    public String preview(long editionId) {
        NewsletterEditionRecord edition = editionRows.find(dslContext, editionId);
        if (edition == null) {
            throw notFound(editionId);
        }
        if (edition.getRenderedHtml() != null) {
            return edition.getRenderedHtml();
        }
        NewsletterTargetDTO target = targetRows.require(dslContext, edition.getTarget());
        return renderer.render(target, toDto(dslContext, target, editionRows.read(dslContext, edition)));
    }

    private NewsletterEditionDTO toDto(DSLContext ctx, NewsletterTargetDTO target, NewsletterEditionRows.Stored stored) {
        NewsletterEditionRecord edition = stored.edition();
        NewsletterEditionStatus status = NewsletterEditionStatus.fromWire(edition.getStatus());
        List<NewsletterContentKey> keys = stored.items().stream().map(NewsletterEditionRows.StoredItem::key).toList();
        Map<NewsletterContentKey, NewsletterContentDTO> content = sources.resolve(ctx, keys);
        Map<NewsletterContentKey, BigDecimal> library = candidateRows.library(ctx, edition.getTarget());

        // Warnings are for an edition still on its way out; a sent one is a record of what went.
        boolean warn = status != NewsletterEditionStatus.SENT;
        Map<NewsletterContentKey, NewsletterCandidateRows.Features> features =
                warn ? candidateRows.features(ctx, edition.getTarget(), keys) : Map.of();
        Map<NewsletterContentKey, List<String>> elsewhere =
                warn ? editionRows.plannedElsewhere(ctx, edition.getTarget(), edition.getId(), keys) : Map.of();
        LocalDate sendDate = edition.getPlannedSendDate() == null ? LocalDate.now() : edition.getPlannedSendDate();

        Map<String, NewsletterEditionRows.StoredCopy> copy = new HashMap<>();
        stored.copy().forEach(written -> copy.put(written.section(), written));
        List<NewsletterEditionDTO.Section> sections = new ArrayList<>();
        for (NewsletterTargetDTO.Section section : target.sections()) {
            if (section.type() == NewsletterSectionType.EDITORIAL) {
                NewsletterEditionRows.StoredCopy written = copy.get(section.code());
                sections.add(new NewsletterEditionDTO.Section(section.code(), List.of(),
                                                              written == null ? null
                                                                      : new NewsletterEditionDTO.Copy(written.headingOverride(),
                                                                                                      written.body())));
                continue;
            }
            List<NewsletterEditionDTO.Item> items =
                    stored.items().stream()
                          .filter(item -> item.section().equals(section.code()))
                          .map(item -> {
                              NewsletterContentDTO itemContent = content.get(item.key());
                              List<String> warnings = warn
                                      ? warnings(itemContent, library.containsKey(item.key()), sendDate,
                                                 features.get(item.key()), elsewhere.getOrDefault(item.key(), List.of()))
                                      : List.of();
                              return new NewsletterEditionDTO.Item(item.key().kind(),
                                                                   item.key().id(),
                                                                   itemContent,
                                                                   item.headlineOverride(),
                                                                   item.blurbOverride(),
                                                                   item.scoreAtPick(),
                                                                   library.get(item.key()),
                                                                   library.containsKey(item.key()),
                                                                   warnings);
                          })
                          .toList();
            sections.add(new NewsletterEditionDTO.Section(section.code(), items, null));
        }

        Map<Long, EditorDTO> editors = editionRows.editors(ctx, Stream.of(edition.getCreatedBy(),
                                                                          edition.getSubmittedBy(),
                                                                          edition.getReviewedBy(),
                                                                          edition.getSentBy())
                                                                      .toList());
        return new NewsletterEditionDTO(edition.getId(),
                                        edition.getTarget(),
                                        status,
                                        edition.getTitle(),
                                        edition.getSubject(),
                                        edition.getPreheader(),
                                        edition.getPlannedSendDate(),
                                        edition.getIssueNumber(),
                                        edition.getReviewNote(),
                                        editors.get(edition.getCreatedBy()),
                                        edition.getSubmittedBy() == null ? null : editors.get(edition.getSubmittedBy()),
                                        edition.getReviewedBy() == null ? null : editors.get(edition.getReviewedBy()),
                                        edition.getSentBy() == null ? null : editors.get(edition.getSentBy()),
                                        edition.getCreatedAt(),
                                        edition.getUpdatedAt(),
                                        edition.getSubmittedAt(),
                                        edition.getReviewedAt(),
                                        edition.getSentAt(),
                                        sections);
    }

    private static List<String> warnings(NewsletterContentDTO content, boolean inLibrary, LocalDate sendDate,
                                         NewsletterCandidateRows.Features features, List<String> elsewhere) {
        List<String> warnings = new ArrayList<>();
        if (content == null) {
            warnings.add("It no longer exists");
            return warnings;
        }
        if (!content.available()) {
            warnings.add(content.kind() == NewsletterContentKind.DEAL ? "The deal is no longer running"
                                                                      : "It is no longer live on the site");
        } else if (content.kind() == NewsletterContentKind.DEAL && content.liveFrom() != null
                   && (sendDate.isBefore(content.liveFrom()) || sendDate.isAfter(content.liveTo()))) {
            warnings.add("The deal is not running on " + NewsletterRenderer.day(sendDate));
        }
        if (!inLibrary) {
            warnings.add("It has been taken out of the library");
        }
        OffsetDateTime lastFeatured = features == null ? null : features.inTarget().lastFeaturedAt();
        if (lastFeatured != null) {
            LocalDate featuredOn = lastFeatured.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
            if (!featuredOn.isBefore(sendDate.minusDays(RECENTLY_FEATURED_DAYS))) {
                warnings.add("Featured in this newsletter on " + NewsletterRenderer.day(featuredOn));
            }
        }
        elsewhere.forEach(title -> warnings.add("Also in the open edition “" + title + "”"));
        return warnings;
    }

    private static NewsletterEditionRecord lock(DSLContext tx, long editionId) {
        NewsletterEditionRecord edition = tx.selectFrom(NEWSLETTER_EDITION)
                                            .where(NEWSLETTER_EDITION.ID.eq(editionId))
                                            .forUpdate()
                                            .fetchOne();
        if (edition == null) {
            throw notFound(editionId);
        }
        return edition;
    }

    private static NewsletterEditionStatus step(NewsletterEditionRecord edition, Action action) {
        NewsletterEditionStatus status = NewsletterEditionStatus.fromWire(edition.getStatus());
        String done = switch (action) {
            case SUBMIT -> "submitted";
            case WITHDRAW -> "withdrawn";
            case APPROVE -> "approved";
            case REQUEST_CHANGES -> "sent back for changes";
            case REOPEN -> "reopened";
            case MARK_SENT -> "marked sent";
        };
        return NewsletterEditionTransitions.next(status, action)
                                           .orElseThrow(() -> new ResponseStatusException(
                                                   HttpStatus.CONFLICT,
                                                   "Edition " + edition.getId() + " is " + status.wire()
                                                   + ", so it cannot be " + done));
    }

    private static void requireReviewer(NewsletterEditionRecord edition, long adminId) {
        if (!NewsletterEditionTransitions.reviewableBy(edition.getSubmittedBy(), adminId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                                              "You submitted this edition, so another editor has to review it");
        }
    }

    private static ResponseStatusException notFound(long editionId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No newsletter edition with id " + editionId);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
