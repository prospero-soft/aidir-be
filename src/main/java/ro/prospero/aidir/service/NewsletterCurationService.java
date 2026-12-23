package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Condition;
import org.jooq.impl.DSL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.NewsletterCandidateDTO;
import ro.prospero.aidir.data.NewsletterCandidateBulkPayload;
import ro.prospero.aidir.data.NewsletterBulkAddResult;
import ro.prospero.aidir.data.NewsletterCandidatePage;
import ro.prospero.aidir.data.NewsletterCandidatePayload;
import ro.prospero.aidir.data.NewsletterCandidateQuery;
import ro.prospero.aidir.data.NewsletterCandidateUpdateRequest;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterSourceDTO;
import ro.prospero.aidir.data.NewsletterSourcePage;
import ro.prospero.aidir.data.NewsletterSourceQuery;
import ro.prospero.aidir.data.NewsletterTargetDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterCandidateRecord;

import java.time.OffsetDateTime;
import java.util.function.Function;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_CANDIDATE;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_CONTENT_FEATURE;

/**
 * The newsletter libraries: content an editor picked for a target from what is on the site, scored for how well it
 * suits that newsletter. A candidate's composite is stored with it, so the library sorts and filters on it, and
 * is recomputed whenever its scores change.
 */
@Service
public class NewsletterCurationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(NewsletterCurationService.class);

    private final DSLContext dslContext;
    private final NewsletterTargetRows targetRows;
    private final NewsletterCandidateRows candidateRows;
    private final NewsletterContentSources sources;

    public NewsletterCurationService(DSLContext dslContext, NewsletterTargetRows targetRows,
                                     NewsletterCandidateRows candidateRows, NewsletterContentSources sources) {
        this.dslContext = dslContext;
        this.targetRows = targetRows;
        this.candidateRows = candidateRows;
        this.sources = sources;
    }

    public List<NewsletterTargetDTO> targets() {
        return targetRows.all(dslContext);
    }

    /**
     * What the picker offers for the target, each with whether it is in the library and when it last went out. The
     * library and recently featured content are left out here, where the newsletter tables are known; the content
     * sources know only their own.
     */
    public NewsletterSourcePage sources(String target, NewsletterSourceQuery query) {
        requireAccepts(targetRows.require(dslContext, target), query.kind());
        String kind = query.kind().wire();
        Function<Field<Long>, Condition> exclusions = id -> {
            Condition condition = DSL.noCondition();
            if (query.hideInLibrary()) {
                condition = condition.andNotExists(DSL.selectOne()
                                                      .from(NEWSLETTER_CANDIDATE)
                                                      .where(NEWSLETTER_CANDIDATE.TARGET.eq(target))
                                                      .and(NEWSLETTER_CANDIDATE.KIND.eq(kind))
                                                      .and(NEWSLETTER_CANDIDATE.CONTENT_ID.eq(id)));
            }
            if (query.restDays() != null) {
                condition = condition.andNotExists(DSL.selectOne()
                                                      .from(NEWSLETTER_CONTENT_FEATURE)
                                                      .where(NEWSLETTER_CONTENT_FEATURE.TARGET.eq(target))
                                                      .and(NEWSLETTER_CONTENT_FEATURE.KIND.eq(kind))
                                                      .and(NEWSLETTER_CONTENT_FEATURE.CONTENT_ID.eq(id))
                                                      .and(NEWSLETTER_CONTENT_FEATURE.LAST_FEATURED_AT
                                                                   .ge(OffsetDateTime.now().minusDays(query.restDays()))));
            }
            return condition;
        };
        NewsletterContentSources.Result result = sources.search(dslContext, query, exclusions);

        List<Long> ids = result.items().stream().map(NewsletterContentDTO::id).toList();
        Map<Long, Long> candidateIds = ids.isEmpty() ? Map.of()
                : candidateRows.candidateIds(dslContext, target, query.kind(), ids);
        Map<NewsletterContentKey, NewsletterCandidateRows.Features> features =
                candidateRows.features(dslContext, target,
                                       ids.stream().map(id -> new NewsletterContentKey(query.kind(), id)).toList());

        List<NewsletterSourceDTO> items =
                result.items().stream()
                      .map(content -> {
                          NewsletterCandidateRows.Features feature =
                                  features.getOrDefault(new NewsletterContentKey(query.kind(), content.id()),
                                                        NewsletterCandidateRows.Features.NONE);
                          return new NewsletterSourceDTO(content, candidateIds.get(content.id()),
                                                         feature.inTarget(), feature.anyTarget());
                      })
                      .toList();
        return new NewsletterSourcePage(items, result.total(), query.page(), query.size(), result.facets());
    }

    public NewsletterCandidatePage candidates(String target, NewsletterCandidateQuery query) {
        targetRows.require(dslContext, target);
        return candidateRows.page(dslContext, target, query);
    }

    /** Only content that can be picked now goes into a library, and only once. */
    public NewsletterCandidateDTO add(long adminId, String target, NewsletterCandidatePayload payload) {
        requireAddable(target, payload.kind(), payload.scores());
        return addOne(adminId, target, new NewsletterContentKey(payload.kind(), payload.contentId()),
                      payload.scores(), payload.note());
    }

    /**
     * Each item is added on its own, as {@link #add} adds one, so one already in the library or no longer live is
     * skipped with the reason rather than failing the others.
     */
    public NewsletterBulkAddResult addAll(long adminId, String target, NewsletterCandidateBulkPayload payload) {
        requireAddable(target, payload.kind(), payload.scores());
        List<NewsletterCandidateDTO> added = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (Long contentId : payload.contentIds().stream().distinct().toList()) {
            try {
                added.add(addOne(adminId, target, new NewsletterContentKey(payload.kind(), contentId),
                                 payload.scores(), payload.note()));
            } catch (ResponseStatusException e) {
                skipped.add(e.getReason());
            }
        }
        return new NewsletterBulkAddResult(added, skipped);
    }

    private void requireAddable(String target, NewsletterContentKind kind, Map<String, Integer> scores) {
        NewsletterTargetDTO newsletter = targetRows.require(dslContext, target);
        requireAccepts(newsletter, kind);
        requireKnownDimensions(newsletter, scores);
    }

    private NewsletterCandidateDTO addOne(long adminId, String target, NewsletterContentKey key,
                                          Map<String, Integer> scores, String note) {
        return dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterContentDTO content = sources.of(key.kind()).resolve(tx, List.of(key.id())).get(key.id());
            if (content == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No " + key.kind().wire() + " with id " + key.id());
            }
            if (!content.available()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                  content.title() + " is no longer live, so it cannot be picked");
            }
            if (!candidateRows.candidateIds(tx, target, key.kind(), List.of(key.id())).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, content.title() + " is already in the library");
            }
            return read(tx, target, insert(tx, adminId, target, key, scores, note));
        });
    }

    /** Replaces the candidate's scores and note. */
    public NewsletterCandidateDTO update(long candidateId, NewsletterCandidateUpdateRequest request) {
        return dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            NewsletterCandidateRecord candidate = candidateRows.lock(tx, candidateId);
            if (candidate == null) {
                throw notFound(candidateId);
            }
            requireKnownDimensions(targetRows.require(tx, candidate.getTarget()), request.scores());

            candidateRows.writeScores(tx, candidateId, request.scores());
            tx.update(NEWSLETTER_CANDIDATE)
              .set(NEWSLETTER_CANDIDATE.COMPOSITE_SCORE,
                   NewsletterScoring.composite(request.scores(), targetRows.weights(tx, candidate.getTarget())))
              .set(NEWSLETTER_CANDIDATE.NOTE, blankToNull(request.note()))
              .set(NEWSLETTER_CANDIDATE.UPDATED_AT, OffsetDateTime.now())
              .where(NEWSLETTER_CANDIDATE.ID.eq(candidateId))
              .execute();
            return read(tx, candidate.getTarget(), candidateId);
        });
    }

    /** The editions that used the candidate keep their own reference to its content. */
    public void remove(long candidateId) {
        if (dslContext.deleteFrom(NEWSLETTER_CANDIDATE).where(NEWSLETTER_CANDIDATE.ID.eq(candidateId)).execute() == 0) {
            throw notFound(candidateId);
        }
    }

    /**
     * Adds up to {@code perKind} pickable items of each kind the target features, at random and with random
     * scores, leaving out what is already in the library. Meant for development.
     *
     * @return how many were added
     */
    public int devFillLibrary(long adminId, String target, int perKind) {
        NewsletterTargetDTO newsletter = targetRows.require(dslContext, target);
        int added = 0;
        for (NewsletterContentKind kind : newsletter.kinds()) {
            for (Long id : sources.of(kind).devPick(dslContext, perKind)) {
                NewsletterContentKey key = new NewsletterContentKey(kind, id);
                try {
                    boolean inserted = dslContext.transactionResult(cfg -> {
                        DSLContext tx = DSL.using(cfg);
                        if (!candidateRows.candidateIds(tx, target, kind, List.of(id)).isEmpty()) {
                            return false;
                        }
                        Map<String, Integer> scores = new HashMap<>();
                        newsletter.dimensions().forEach(dimension -> scores.put(dimension.code(),
                                                                                 ThreadLocalRandom.current().nextInt(20, 101)));
                        insert(tx, adminId, target, key, scores, null);
                        return true;
                    });
                    if (inserted) {
                        added++;
                    }
                } catch (RuntimeException e) {
                    LOGGER.warn("Could not add {} {} to the {} library", kind.wire(), id, target, e);
                }
            }
        }
        return added;
    }

    private long insert(DSLContext tx, long adminId, String target, NewsletterContentKey key,
                        Map<String, Integer> scores, String note) {
        NewsletterCandidateRecord candidate = tx.newRecord(NEWSLETTER_CANDIDATE);
        candidate.setTarget(target);
        NewsletterCandidateRows.setContent(candidate, key);
        candidate.setNote(blankToNull(note));
        candidate.setCompositeScore(NewsletterScoring.composite(scores, targetRows.weights(tx, target)));
        candidate.setAddedBy(adminId);
        candidate.store();
        candidateRows.writeScores(tx, candidate.getId(), scores);
        return candidate.getId();
    }

    /** Read back rather than mapped from the stored record, which lacks the columns the database generates. */
    private NewsletterCandidateDTO read(DSLContext tx, String target, long candidateId) {
        NewsletterCandidateRecord row = tx.selectFrom(NEWSLETTER_CANDIDATE)
                                          .where(NEWSLETTER_CANDIDATE.ID.eq(candidateId))
                                          .fetchOne();
        return candidateRows.toDtos(tx, target, List.of(row)).getFirst();
    }

    private static void requireAccepts(NewsletterTargetDTO newsletter, NewsletterContentKind kind) {
        if (!newsletter.kinds().contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                              newsletter.label() + " does not feature " + kind.wire() + "s");
        }
    }

    private static void requireKnownDimensions(NewsletterTargetDTO newsletter, Map<String, Integer> scores) {
        Set<String> known = newsletter.dimensions().stream()
                                      .map(NewsletterTargetDTO.Dimension::code)
                                      .collect(Collectors.toSet());
        List<String> unknown = scores.keySet().stream()
                                     .filter(code -> !known.contains(code))
                                     .sorted()
                                     .map(code -> "scores." + code + ": Not a scoring dimension")
                                     .toList();
        if (!unknown.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the scores failed.", unknown);
        }
    }

    private static ResponseStatusException notFound(long candidateId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No newsletter candidate with id " + candidateId);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
