package ro.prospero.aidir.data;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * The whole edition as the composer saves it, replacing what was stored. A section left out is emptied.
 * Content sections carry {@code items} in order and editorial sections {@code copy}; what the template asks of
 * each is checked by {@link ro.prospero.aidir.service.NewsletterEditionRules}.
 */
public record NewsletterEditionPayload(@NotBlank @Size(max = 200) String title,
                                       @Size(max = 150) String subject,
                                       @Size(max = 200) String preheader,
                                       LocalDate plannedSendDate,
                                       @NotNull @Size(max = 30) List<@NotNull @Valid Section> sections) {

    public record Section(@NotBlank String code,
                          @Size(max = 50) List<@NotNull @Valid Item> items,
                          @Valid Copy copy) {
    }

    public record Item(@NotNull NewsletterContentKind kind,
                       @NotNull Long contentId,
                       @Size(max = 200) String headlineOverride,
                       @Size(max = 600) String blurbOverride) {
    }

    public record Copy(@Size(max = 200) String headingOverride,
                       @NotNull @Size(max = 200) List<@NotNull @Valid ArticleBlock> body) {
    }
}
