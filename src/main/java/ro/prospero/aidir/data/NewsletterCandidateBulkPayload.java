package ro.prospero.aidir.data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/** Several items of one kind added to a library with the same scores and note. */
public record NewsletterCandidateBulkPayload(@NotNull NewsletterContentKind kind,
                                             @NotNull @Size(min = 1, max = 50) List<@NotNull Long> contentIds,
                                             @NotNull Map<@NotBlank String, @NotNull @Min(0) @Max(100) Integer> scores,
                                             @Size(max = 500) String note) {
}
