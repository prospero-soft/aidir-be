package ro.prospero.aidir.data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * A whole tool promotion, as the vendor edits it and the admin reviews it, in the shape the form saves.
 * {@code cancelledAt} is set on an approved promotion the vendor stopped early. Mirrors ToolPromotion in
 * aidir-fe (src/types/toolPromotion.ts).
 */
public record ToolPromotionDTO(long id,
                               DealStatus status,
                               long toolId,
                               List<ToolPlacement> placements,
                               String sponsoredLabel,
                               String campaign,
                               String internalCampaignId,
                               String headline,
                               String shortDescription,
                               String category,
                               Map<String, DealPayload.Schedule> schedules,
                               String rejectionReason,
                               OffsetDateTime createdAt,
                               OffsetDateTime updatedAt,
                               OffsetDateTime submittedAt,
                               OffsetDateTime reviewedAt,
                               OffsetDateTime cancelledAt) {
}
