package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.JsonbArrays;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.data.ToolCardDTO;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.data.ToolPromotionDTO;
import ro.prospero.aidir.data.ToolPromotionPayload;
import ro.prospero.aidir.data.ToolPromotionReviewDTO;
import ro.prospero.aidir.exception.SlotUnavailableException;
import ro.prospero.aidir.jooq.generated.tables.records.ToolPromotionRecord;
import ro.prospero.aidir.jooq.generated.tables.records.ToolRecord;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.TOOL;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION_PLACEMENT;

/**
 * The admin's side of tool promotions: the queue of submitted promotions and the verdict on each. An
 * approved promotion goes live on the dates it booked when it was submitted; a rejected one gives them up.
 */
@Service
public class ToolPromotionReviewService {
    /** The internal campaign id the Dev Console's tool promo slot filler gives its promotions, so it can clear them. */
    public static final String DEV_PROMO_CAMPAIGN = "dev-tool-promo-slots";

    private static final Logger LOGGER = LoggerFactory.getLogger(ToolPromotionReviewService.class);

    private final DSLContext dslContext;
    private final ToolPromotionRows rows;
    private final ToolPromotionService toolPromotionService;
    private final ToolCards toolCards;
    private final DevVendorAccounts devVendors;
    private final VendorContacts vendorContacts;
    private final PromoBookingService promoBookings;
    private final ToolSlotHoldService toolSlotHolds;

    public ToolPromotionReviewService(DSLContext dslContext, ToolPromotionRows rows,
                                      ToolPromotionService toolPromotionService, ToolCards toolCards,
                                      DevVendorAccounts devVendors, VendorContacts vendorContacts,
                                      PromoBookingService promoBookings, ToolSlotHoldService toolSlotHolds) {
        this.dslContext = dslContext;
        this.rows = rows;
        this.toolPromotionService = toolPromotionService;
        this.toolCards = toolCards;
        this.devVendors = devVendors;
        this.vendorContacts = vendorContacts;
        this.promoBookings = promoBookings;
        this.toolSlotHolds = toolSlotHolds;
    }

    /** The promotions waiting for a verdict, oldest submission first, each with the listing it promotes. */
    public List<ToolPromotionReviewDTO> queue() {
        List<ToolPromotionRows.StoredPromotion> pending = rows.read(dslContext,
                                                                    TOOL_PROMOTION.STATUS.eq(DealStatus.PENDING.wire()),
                                                                    TOOL_PROMOTION.SUBMITTED_AT.asc());
        if (pending.isEmpty()) {
            return List.of();
        }

        List<ToolRecord> tools = dslContext.selectFrom(TOOL)
                                           .where(TOOL.ID.in(pending.stream().map(s -> s.promotion().toolId()).toList()))
                                           .fetch();
        Map<Long, ToolCardDTO> cards = toolCards.toCards(tools)
                                                .stream()
                                                .collect(Collectors.toMap(ToolCardDTO::id, Function.identity()));
        Map<Long, VendorContacts.Contact> vendors =
                vendorContacts.of(pending.stream().map(ToolPromotionRows.StoredPromotion::accountId).toList());

        return pending.stream().map(stored -> {
            VendorContacts.Contact vendor = VendorContacts.orUnknown(vendors, stored.accountId());
            return new ToolPromotionReviewDTO(stored.promotion(), cards.get(stored.promotion().toolId()),
                                              stored.accountId(), vendor.name(), vendor.email());
        }).toList();
    }

    /** Approving twice is the same as approving once; approving anything not pending is a conflict. */
    public void approve(long promotionId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            DealStatus status = DealStatus.fromWire(lock(tx, promotionId).getStatus());
            if (status == DealStatus.APPROVED) {
                return;
            }
            requirePending(status, promotionId);

            tx.update(TOOL_PROMOTION)
              .set(TOOL_PROMOTION.STATUS, DealStatus.APPROVED.wire())
              .set(TOOL_PROMOTION.REVIEWED_AT, OffsetDateTime.now())
              .setNull(TOOL_PROMOTION.REJECTION_REASON)
              .where(TOOL_PROMOTION.ID.eq(promotionId))
              .execute();
        });
    }

    /** A rejected promotion gives up the dates it booked, and books anew when it is resubmitted. */
    public void reject(long promotionId, String reason) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            requirePending(DealStatus.fromWire(lock(tx, promotionId).getStatus()), promotionId);
            promoBookings.deleteBookingsOf(tx, SubjectKind.TOOL, promotionId);

            tx.update(TOOL_PROMOTION)
              .set(TOOL_PROMOTION.STATUS, DealStatus.REJECTED.wire())
              .set(TOOL_PROMOTION.REVIEWED_AT, OffsetDateTime.now())
              .set(TOOL_PROMOTION.REJECTION_REASON, reason.trim())
              .where(TOOL_PROMOTION.ID.eq(promotionId))
              .execute();
        });
    }

    /** Approves the whole queue, logging and skipping a promotion that fails. Meant for development. */
    public void devApproveAll() {
        List<Long> pending = dslContext.select(TOOL_PROMOTION.ID)
                                       .from(TOOL_PROMOTION)
                                       .where(TOOL_PROMOTION.STATUS.eq(DealStatus.PENDING.wire()))
                                       .orderBy(TOOL_PROMOTION.SUBMITTED_AT.asc())
                                       .fetch(TOOL_PROMOTION.ID);
        for (Long promotionId : pending) {
            try {
                approve(promotionId);
            } catch (RuntimeException e) {
                LOGGER.warn("Could not approve tool promotion {} while approving the queue", promotionId, e);
            }
        }
    }

    /**
     * Creates and submits a promotion for the vendor {@link DevVendorAccounts#withPublishedToolAt} picks,
     * through the vendor's own Save and Submit. A browse-category placement with no category is given the
     * tool's first, since the caller cannot know which the vendor's tool has. Meant for development.
     *
     * @param startedDaysAgo moves the promotion's start dates back once it is submitted, for one that is
     *                       already under way; null leaves them
     */
    public ToolPromotionDTO devSubmit(int vendorIndex, Integer startedDaysAgo, ToolPromotionPayload payload) {
        long accountId = devVendors.withPublishedToolAt(vendorIndex);
        ToolPromotionPayload categorised = payload;
        if (payload.category() == null && payload.placements().contains(ToolPlacement.BROWSE_CATEGORY)) {
            List<String> categories = JsonbArrays.readStringArray(
                    ToolPromotionService.vendorTool(dslContext, accountId).getCategories());
            categorised = new ToolPromotionPayload(payload.placements(), payload.sponsoredLabel(), payload.campaign(),
                                                   payload.internalCampaignId(), payload.headline(),
                                                   payload.shortDescription(),
                                                   categories.isEmpty() ? null : categories.getFirst(),
                                                   payload.schedules());
        }

        ToolPromotionDTO draft = toolPromotionService.create(accountId, categorised);
        ToolPromotionDTO submitted;
        try {
            submitted = toolPromotionService.submit(accountId, draft.id(), null);
        } catch (SlotUnavailableException refused) {
            devDelete(draft.id());
            throw refused;
        }
        if (startedDaysAgo == null || startedDaysAgo <= 0) {
            return submitted;
        }
        try {
            dslContext.transaction(cfg -> {
                DSLContext tx = DSL.using(cfg);
                tx.update(TOOL_PROMOTION_PLACEMENT)
                  .set(TOOL_PROMOTION_PLACEMENT.START_DATE,
                       DSL.field("{0} - {1}", SQLDataType.LOCALDATE, TOOL_PROMOTION_PLACEMENT.START_DATE,
                                 DSL.inline(startedDaysAgo)))
                  .where(TOOL_PROMOTION_PLACEMENT.PROMOTION_ID.eq(submitted.id()))
                  .execute();
                if (!toolSlotHolds.devShiftBack(tx, submitted.id(), startedDaysAgo)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                      "No room to start this promotion " + startedDaysAgo
                                                      + " days ago: its slots were already booked then.");
                }
            });
        } catch (RuntimeException refused) {
            devDelete(submitted.id());
            throw refused;
        }
        return toolPromotionService.get(accountId, submitted.id());
    }

    /** Deletes the promotions the Dev Console's tool promo slot filler made, with the slots they booked. */
    public int devClearPromos() {
        List<Long> ids = dslContext.select(TOOL_PROMOTION.ID)
                                   .from(TOOL_PROMOTION)
                                   .where(TOOL_PROMOTION.INTERNAL_CAMPAIGN_ID.eq(DEV_PROMO_CAMPAIGN))
                                   .fetch(TOOL_PROMOTION.ID);
        ids.forEach(this::devDelete);
        return ids.size();
    }

    /** Whatever the promotion's status. Its placements and bookings go with it: both cascade. */
    private void devDelete(long promotionId) {
        dslContext.deleteFrom(TOOL_PROMOTION).where(TOOL_PROMOTION.ID.eq(promotionId)).execute();
    }

    private static ToolPromotionRecord lock(DSLContext tx, long promotionId) {
        ToolPromotionRecord promotion = tx.selectFrom(TOOL_PROMOTION)
                                          .where(TOOL_PROMOTION.ID.eq(promotionId))
                                          .forUpdate()
                                          .fetchOne();
        if (promotion == null) {
            throw ToolPromotionService.notFound(promotionId);
        }
        return promotion;
    }

    private static void requirePending(DealStatus status, long promotionId) {
        if (status != DealStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                                              "Tool promotion " + promotionId + " is " + status.wire()
                                              + ", not waiting for review");
        }
    }
}
