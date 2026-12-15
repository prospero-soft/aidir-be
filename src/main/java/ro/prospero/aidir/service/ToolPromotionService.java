package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.JsonbArrays;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.data.ToolPromotionDTO;
import ro.prospero.aidir.data.ToolPromotionPayload;
import ro.prospero.aidir.data.ToolPromotionSummaryDTO;
import ro.prospero.aidir.data.ToolPromotionSummaryDTO.PlacementSchedule;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.exception.SlotUnavailableException;
import ro.prospero.aidir.jooq.generated.tables.records.ToolPromotionRecord;
import ro.prospero.aidir.jooq.generated.tables.records.ToolRecord;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static ro.prospero.aidir.jooq.generated.Tables.CATEGORY;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION_PLACEMENT;

/**
 * A vendor's own tool promotions: saving drafts, submitting them for review, withdrawing them from it,
 * cancelling approved ones, and deleting the ones not yet approved.
 *
 * <p>A promotion is of the vendor's listed tool, so creating one needs a listing, and submitting one needs it
 * to still be published. As in {@link DealService}, every query is scoped by the account as well as the id,
 * so another vendor's promotion answers as one that does not exist, and only draft and rejected promotions
 * can be changed.
 */
@Service
public class ToolPromotionService {
    private final DSLContext dslContext;
    private final ToolPromotionRows rows;
    private final ToolSlotHoldService toolSlotHolds;
    private final PromoBookingService promoBookings;

    public ToolPromotionService(DSLContext dslContext, ToolPromotionRows rows, ToolSlotHoldService toolSlotHolds,
                                PromoBookingService promoBookings) {
        this.dslContext = dslContext;
        this.rows = rows;
        this.toolSlotHolds = toolSlotHolds;
        this.promoBookings = promoBookings;
    }

    public List<ToolPromotionSummaryDTO> list(long accountId) {
        List<ToolPromotionRows.StoredPromotion> stored = rows.read(dslContext,
                                                                   TOOL_PROMOTION.ACCOUNT_ID.eq(accountId),
                                                                   TOOL_PROMOTION.UPDATED_AT.desc());
        Map<Long, String> toolNames = dslContext.select(TOOL.ID, TOOL.NAME)
                                                .from(TOOL)
                                                .where(TOOL.ID.in(stored.stream()
                                                                        .map(s -> s.promotion().toolId())
                                                                        .toList()))
                                                .fetchMap(TOOL.ID, TOOL.NAME);
        return stored.stream()
                     .map(s -> summaryOf(s.promotion(), toolNames.get(s.promotion().toolId())))
                     .toList();
    }

    public ToolPromotionDTO get(long accountId, long promotionId) {
        return rows.readOne(dslContext,
                            TOOL_PROMOTION.ID.eq(promotionId).and(TOOL_PROMOTION.ACCOUNT_ID.eq(accountId)))
                   .map(ToolPromotionRows.StoredPromotion::promotion)
                   .orElseThrow(() -> notFound(promotionId));
    }

    public ToolPromotionDTO create(long accountId, ToolPromotionPayload payload) {
        long promotionId = dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            ToolRecord tool = vendorTool(tx, accountId);
            checkPayload(tx, payload, tool);
            Long id = tx.insertInto(TOOL_PROMOTION)
                        .set(TOOL_PROMOTION.ACCOUNT_ID, accountId)
                        .set(TOOL_PROMOTION.TOOL_ID, tool.getId())
                        .set(TOOL_PROMOTION.SPONSORED_LABEL, payload.sponsoredLabel())
                        .set(TOOL_PROMOTION.CAMPAIGN, payload.campaign())
                        .set(TOOL_PROMOTION.INTERNAL_CAMPAIGN_ID, payload.internalCampaignId())
                        .set(TOOL_PROMOTION.HEADLINE, payload.headline())
                        .set(TOOL_PROMOTION.SHORT_DESCRIPTION, payload.shortDescription())
                        .set(TOOL_PROMOTION.CATEGORY, payload.category())
                        .returningResult(TOOL_PROMOTION.ID)
                        .fetchOne(TOOL_PROMOTION.ID);
            if (id == null) {
                throw new IllegalStateException("Creating the tool promotion returned no id");
            }
            writePlacements(tx, id, payload);
            return id;
        });
        return get(accountId, promotionId);
    }

    /** Replaces the promotion's content with the payload's, and makes it a draft. */
    public ToolPromotionDTO update(long accountId, long promotionId, ToolPromotionPayload payload) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            ToolPromotionRecord promotion = lockOwned(tx, accountId, promotionId);
            requireEditable(promotion);
            checkPayload(tx, payload, tx.selectFrom(TOOL).where(TOOL.ID.eq(promotion.getToolId())).fetchOne());

            tx.update(TOOL_PROMOTION)
              .set(TOOL_PROMOTION.STATUS, DealStatus.DRAFT.wire())
              .set(TOOL_PROMOTION.SPONSORED_LABEL, payload.sponsoredLabel())
              .set(TOOL_PROMOTION.CAMPAIGN, payload.campaign())
              .set(TOOL_PROMOTION.INTERNAL_CAMPAIGN_ID, payload.internalCampaignId())
              .set(TOOL_PROMOTION.HEADLINE, payload.headline())
              .set(TOOL_PROMOTION.SHORT_DESCRIPTION, payload.shortDescription())
              .set(TOOL_PROMOTION.CATEGORY, payload.category())
              .setNull(TOOL_PROMOTION.REJECTION_REASON)
              .set(TOOL_PROMOTION.UPDATED_AT, OffsetDateTime.now())
              .where(TOOL_PROMOTION.ID.eq(promotionId))
              .execute();
            tx.deleteFrom(TOOL_PROMOTION_PLACEMENT)
              .where(TOOL_PROMOTION_PLACEMENT.PROMOTION_ID.eq(promotionId))
              .execute();
            writePlacements(tx, promotionId, payload);
        });
        return get(accountId, promotionId);
    }

    /**
     * Sends the promotion to review once it is complete, booking its placements for good: a pending promotion
     * keeps its dates while it waits, and loses them only if it is rejected or withdrawn. What is checked is
     * the promotion as saved: the form saves before it submits.
     *
     * @param holdId the submitting form's hold, released once the promotion is booked; null when there is none
     */
    public ToolPromotionDTO submit(long accountId, long promotionId, UUID holdId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            ToolPromotionRecord record = lockOwned(tx, accountId, promotionId);
            requireEditable(record);
            ToolRecord tool = tx.selectFrom(TOOL).where(TOOL.ID.eq(record.getToolId())).fetchOne();
            if (tool == null || !Boolean.TRUE.equals(tool.getPublished())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                  "Your tool must be listed before you can submit a promotion.");
            }

            ToolPromotionDTO promotion = rows.readOne(tx, TOOL_PROMOTION.ID.eq(promotionId))
                                             .map(ToolPromotionRows.StoredPromotion::promotion)
                                             .orElseThrow(() -> notFound(promotionId));
            List<String> violations = ToolPromotionSubmissionRules.check(
                    promotion, JsonbArrays.readStringArray(tool.getCategories()), LocalDate.now());
            if (!violations.isEmpty()) {
                throw new ApiPayloadValidationException("This promotion is not ready to submit yet.", violations);
            }

            OffsetDateTime now = OffsetDateTime.now();
            List<String> unavailable = toolSlotHolds.bookForSubmit(tx, accountId, promotion, now);
            if (!unavailable.isEmpty()) {
                throw new SlotUnavailableException(unavailable);
            }

            tx.update(TOOL_PROMOTION)
              .set(TOOL_PROMOTION.STATUS, DealStatus.PENDING.wire())
              .set(TOOL_PROMOTION.SUBMITTED_AT, now)
              .set(TOOL_PROMOTION.UPDATED_AT, now)
              .setNull(TOOL_PROMOTION.REJECTION_REASON)
              .where(TOOL_PROMOTION.ID.eq(promotionId))
              .execute();
        });
        if (holdId != null) {
            toolSlotHolds.deleteHold(accountId, holdId);
        }
        return get(accountId, promotionId);
    }

    /** Takes a pending promotion back out of review, as a draft, giving up the dates it booked. */
    public ToolPromotionDTO withdraw(long accountId, long promotionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            DealStatus status = DealStatus.fromWire(lockOwned(tx, accountId, promotionId).getStatus());
            if (status != DealStatus.PENDING) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                  "Only a promotion waiting for review can be withdrawn.");
            }
            promoBookings.deleteBookingsOf(tx, SubjectKind.TOOL, promotionId);
            tx.update(TOOL_PROMOTION)
              .set(TOOL_PROMOTION.STATUS, DealStatus.DRAFT.wire())
              .setNull(TOOL_PROMOTION.SUBMITTED_AT)
              .set(TOOL_PROMOTION.UPDATED_AT, OffsetDateTime.now())
              .where(TOOL_PROMOTION.ID.eq(promotionId))
              .execute();
        });
        return get(accountId, promotionId);
    }

    /**
     * Stops an approved promotion from today: it leaves its slots at once, and the days it had not run yet
     * are free for others. Cancelling twice is the same as once.
     */
    public ToolPromotionDTO cancel(long accountId, long promotionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            ToolPromotionRecord promotion = lockOwned(tx, accountId, promotionId);
            if (promotion.getCancelledAt() != null) {
                return;
            }
            if (DealStatus.fromWire(promotion.getStatus()) != DealStatus.APPROVED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                  "Only an approved promotion can be cancelled.");
            }
            OffsetDateTime now = OffsetDateTime.now();
            promoBookings.endFrom(tx, SubjectKind.TOOL, promotionId, LocalDate.now());
            tx.update(TOOL_PROMOTION)
              .set(TOOL_PROMOTION.CANCELLED_AT, now)
              .set(TOOL_PROMOTION.UPDATED_AT, now)
              .where(TOOL_PROMOTION.ID.eq(promotionId))
              .execute();
        });
        return get(accountId, promotionId);
    }

    public void delete(long accountId, long promotionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            requireEditable(lockOwned(tx, accountId, promotionId));
            // The placements go with it, and on to any bookings: both cascade.
            tx.deleteFrom(TOOL_PROMOTION).where(TOOL_PROMOTION.ID.eq(promotionId)).execute();
        });
    }

    private void writePlacements(DSLContext tx, long promotionId, ToolPromotionPayload payload) {
        for (ToolPlacement placement : new LinkedHashSet<>(payload.placements())) {
            rows.insertPlacement(tx, promotionId, placement, payload.schedules().get(placement.wire()));
        }
    }

    /**
     * The listing the vendor's promotions are of. A vendor has one tool for now; should there be several, the
     * newest answers, as on the vendor's dashboard.
     */
    static ToolRecord vendorTool(DSLContext ctx, long accountId) {
        ToolRecord tool = ctx.selectFrom(TOOL)
                             .where(TOOL.ACCOUNT_ID.eq(accountId))
                             .orderBy(TOOL.APPROVED_AT.desc(), TOOL.ID.desc())
                             .limit(1)
                             .fetchOne();
        if (tool == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                                              "Your tool must be approved and listed before you can promote it.");
        }
        return tool;
    }

    /**
     * What Bean Validation cannot say about the payload: that its schedules belong to placements it chose,
     * and that its category exists and is one of the tool's.
     */
    private static void checkPayload(DSLContext tx, ToolPromotionPayload payload, ToolRecord tool) {
        List<String> violations = new ArrayList<>();
        Set<String> chosen = new HashSet<>();
        payload.placements().forEach(placement -> chosen.add(placement.wire()));

        payload.schedules().keySet().forEach(key -> {
            if (ToolPlacement.find(key).isEmpty()) {
                violations.add("schedules." + key + ": not a placement");
            } else if (!chosen.contains(key)) {
                violations.add("schedules." + key + ": the placement is not chosen");
            }
        });

        String category = payload.category();
        if (category != null) {
            if (!tx.fetchExists(CATEGORY, CATEGORY.NAME.eq(category))) {
                violations.add("category: unknown category '" + category + "'");
            } else if (tool != null && !JsonbArrays.readStringArray(tool.getCategories()).contains(category)) {
                violations.add("category: Choose one of your tool's categories");
            }
        }

        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the promotion failed.", violations);
        }
    }

    private static ToolPromotionRecord lockOwned(DSLContext tx, long accountId, long promotionId) {
        ToolPromotionRecord promotion = tx.selectFrom(TOOL_PROMOTION)
                                          .where(TOOL_PROMOTION.ID.eq(promotionId))
                                          .and(TOOL_PROMOTION.ACCOUNT_ID.eq(accountId))
                                          .forUpdate()
                                          .fetchOne();
        if (promotion == null) {
            throw notFound(promotionId);
        }
        return promotion;
    }

    private static void requireEditable(ToolPromotionRecord promotion) {
        DealStatus status = DealStatus.fromWire(promotion.getStatus());
        if (!status.editable()) {
            String detail = status == DealStatus.PENDING
                    ? "This promotion is waiting for review and can't be changed."
                    : "This promotion has been approved and can't be changed.";
            throw new ResponseStatusException(HttpStatus.CONFLICT, detail);
        }
    }

    private static ToolPromotionSummaryDTO summaryOf(ToolPromotionDTO promotion, String toolName) {
        String headline = promotion.headline();
        String title = headline != null && !headline.isBlank() ? headline : toolName;
        return new ToolPromotionSummaryDTO(promotion.id(), promotion.status(), title, promotion.placements(),
                                           schedulesOf(promotion), promotion.campaign(),
                                           promotion.rejectionReason(), promotion.createdAt(),
                                           promotion.updatedAt(), promotion.submittedAt(), promotion.reviewedAt(),
                                           promotion.cancelledAt());
    }

    private static List<PlacementSchedule> schedulesOf(ToolPromotionDTO promotion) {
        List<PlacementSchedule> schedules = new ArrayList<>();
        for (ToolPlacement placement : promotion.placements()) {
            Schedule schedule = promotion.schedules().get(placement.wire());
            if (schedule == null || schedule.startDate() == null) {
                continue;
            }
            LocalDate start = schedule.startDate();
            Integer days = schedule.durationDays();
            schedules.add(new PlacementSchedule(placement, start, days == null ? null : start.plusDays(days - 1L)));
        }
        return schedules;
    }

    static ResponseStatusException notFound(long promotionId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No tool promotion with id " + promotionId);
    }
}
