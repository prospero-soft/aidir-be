package ro.prospero.aidir.data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** Replaces the candidate's scores and note: a dimension left out of {@code scores} is unscored. */
public record NewsletterCandidateUpdateRequest(@NotNull Map<@NotBlank String, @NotNull @Min(0) @Max(100) Integer> scores,
                                               @Size(max = 500) String note) {
}
