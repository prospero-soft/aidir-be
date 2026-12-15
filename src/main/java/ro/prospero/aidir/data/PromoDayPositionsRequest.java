package ro.prospero.aidir.data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** A day's new positions; 0 closes it. */
public record PromoDayPositionsRequest(@NotNull @Min(0) @Max(100) Integer positions) {
}
