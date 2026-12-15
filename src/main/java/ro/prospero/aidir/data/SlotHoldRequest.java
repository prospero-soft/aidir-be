package ro.prospero.aidir.data;

import jakarta.validation.Valid;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

/**
 * Everything an open purchase form wants held, which replaces whatever it held before. {@code P} is the
 * form's placement vocabulary: a deal {@link Placement} or a {@link ToolPlacement}. {@code category} is the
 * deal's or the promotion's, for the placements split by category. An item's {@code shares} is how much of
 * one position it wants, counted in its slot's shares of a position; null is the whole position. An empty {@code items} releases
 * the hold. Mirrors SlotHoldRequest in aidir-fe (src/types/dealSlots.ts).
 */
public record SlotHoldRequest<P extends PromoPlacement>(String category,
                                                        @NotNull List<@NotNull @Valid Item<P>> items) {

    public record Item<P extends PromoPlacement>(@NotNull P placement,
                                                 @NotNull @FutureOrPresent(message = DealPayload.PAST_START)
                                                 LocalDate startDate,
                                                 @NotNull @Min(1) @Max(366) Integer durationDays,
                                                 @Min(1) Integer shares) {
    }
}
