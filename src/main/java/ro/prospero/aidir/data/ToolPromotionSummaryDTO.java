package ro.prospero.aidir.data;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * A row of the vendor's own promotion list. {@code title} is the promotion's headline, else the tool's name.
 * {@code schedules} has one entry per placement with a start date, so the dashboard can tell a running
 * promotion from a scheduled or ended one. Mirrors ToolPromotionSummary in aidir-fe (src/types/toolPromotion.ts).
 */
public record ToolPromotionSummaryDTO(long id,
                                      DealStatus status,
                                      String title,
                                      List<ToolPlacement> placements,
                                      List<PlacementSchedule> schedules,
                                      String campaign,
                                      String rejectionReason,
                                      OffsetDateTime createdAt,
                                      OffsetDateTime updatedAt,
                                      OffsetDateTime submittedAt,
                                      OffsetDateTime reviewedAt,
                                      OffsetDateTime cancelledAt) {

    /** {@code endDate} is the last day the placement runs, as the tool_promotion_placement table computes it. */
    public record PlacementSchedule(ToolPlacement placement, LocalDate startDate, LocalDate endDate) {
    }
}
