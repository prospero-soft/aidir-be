package ro.prospero.aidir.data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** {@code scores} are by dimension code; a dimension left out stays unscored. */
public record NewsletterCandidatePayload(@NotNull NewsletterContentKind kind,
                                         @NotNull Long contentId,
                                         @NotNull Map<@NotBlank String, @NotNull @Min(0) @Max(100) Integer> scores,
                                         @Size(max = 500) String note) {
}
