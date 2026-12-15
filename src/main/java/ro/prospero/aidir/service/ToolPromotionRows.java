package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Result;
import org.jooq.SortField;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.data.ToolPromotionDTO;
import ro.prospero.aidir.jooq.generated.tables.records.ToolPromotionPlacementRecord;
import ro.prospero.aidir.jooq.generated.tables.records.ToolPromotionRecord;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION_PLACEMENT;

/**
 * The tool promotion tables, read into {@link ToolPromotionDTO} and written from the form's schedules. The
 * vendor, review and public services all go through here. Every method takes the DSLContext to run on.
 */
@Component
public class ToolPromotionRows {

    /** A promotion with the account it belongs to, which the DTO leaves out. */
    public record StoredPromotion(long accountId, ToolPromotionDTO promotion) {
    }

    public List<StoredPromotion> read(DSLContext ctx, Condition condition, SortField<?>... order) {
        List<ToolPromotionRecord> promotions = ctx.selectFrom(TOOL_PROMOTION).where(condition).orderBy(order).fetch();
        if (promotions.isEmpty()) {
            return List.of();
        }
        // One query for the placements of every promotion read, not one per promotion.
        Map<Long, Result<ToolPromotionPlacementRecord>> placements =
                ctx.selectFrom(TOOL_PROMOTION_PLACEMENT)
                   .where(TOOL_PROMOTION_PLACEMENT.PROMOTION_ID.in(
                           promotions.stream().map(ToolPromotionRecord::getId).toList()))
                   .fetchGroups(TOOL_PROMOTION_PLACEMENT.PROMOTION_ID);

        return promotions.stream()
                         .map(row -> new StoredPromotion(row.getAccountId(),
                                                         toDto(row, placements.get(row.getId()))))
                         .toList();
    }

    public Optional<StoredPromotion> readOne(DSLContext ctx, Condition condition) {
        return read(ctx, condition).stream().findFirst();
    }

    /** {@code schedule} is null for a placement a draft has chosen but not scheduled, which is then just its key. */
    public void insertPlacement(DSLContext tx, long promotionId, ToolPlacement placement, Schedule schedule) {
        ToolPromotionPlacementRecord row = tx.newRecord(TOOL_PROMOTION_PLACEMENT);
        row.setPromotionId(promotionId);
        row.setPlacement(placement.wire());
        if (schedule != null) {
            row.setStartDate(schedule.startDate());
            row.setDurationDays(schedule.durationDays());
            row.setShares(schedule.shares());
        }
        row.insert();
    }

    /** Placements in the vocabulary's order, so the form's tabs come back as they went in. */
    private static ToolPromotionDTO toDto(ToolPromotionRecord row, List<ToolPromotionPlacementRecord> placementRows) {
        List<ToolPromotionPlacementRecord> sorted = placementRows == null ? List.of() : placementRows.stream()
                .sorted(Comparator.comparing(placement -> ToolPlacement.fromWire(placement.getPlacement())))
                .toList();
        Map<String, Schedule> schedules = new LinkedHashMap<>();
        sorted.forEach(placement -> schedules.put(placement.getPlacement(),
                                                  new Schedule(placement.getDurationDays(),
                                                               placement.getStartDate(),
                                                               placement.getShares())));
        return new ToolPromotionDTO(row.getId(),
                                    DealStatus.fromWire(row.getStatus()),
                                    row.getToolId(),
                                    sorted.stream().map(placement -> ToolPlacement.fromWire(placement.getPlacement()))
                                          .toList(),
                                    row.getSponsoredLabel(),
                                    row.getCampaign(),
                                    row.getInternalCampaignId(),
                                    row.getHeadline(),
                                    row.getShortDescription(),
                                    row.getCategory(),
                                    schedules,
                                    row.getRejectionReason(),
                                    row.getCreatedAt(),
                                    row.getUpdatedAt(),
                                    row.getSubmittedAt(),
                                    row.getReviewedAt(),
                                    row.getCancelledAt());
    }
}
