package ro.prospero.aidir.data;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ro.prospero.aidir.data.DealPayload.Schedule;

import java.util.List;
import java.util.Map;

/**
 * What the tool promotion form saves. Mirrors buildToolPromotionPayload in aidir-fe
 * (src/components/tool-promotion/toolPromotionPayload.ts).
 *
 * <p>As with a deal, a draft may be saved half-filled; whether a promotion is complete enough to review is
 * decided on submit, by {@link ro.prospero.aidir.service.ToolPromotionSubmissionRules}.
 *
 * <p>{@code headline} and {@code shortDescription} stand in for the listing's name and short description in
 * the promoted rows; null keeps the listing's own. {@code category} is the one of the tool's categories the
 * browse-category placement is held in. {@code schedules} is keyed by {@link ToolPlacement#wire()}.
 */
public record ToolPromotionPayload(@NotNull List<ToolPlacement> placements,
                                   @Size(max = 60) String sponsoredLabel,
                                   @Size(max = 100) String campaign,
                                   @Size(max = 100) String internalCampaignId,
                                   @Size(max = 200) String headline,
                                   @Size(max = 80) String shortDescription,
                                   String category,
                                   @NotNull Map<String, @Valid Schedule> schedules) {
}
