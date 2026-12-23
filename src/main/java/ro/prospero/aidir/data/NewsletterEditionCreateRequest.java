package ro.prospero.aidir.data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record NewsletterEditionCreateRequest(@NotBlank String target,
                                             @NotBlank @Size(max = 200) String title,
                                             LocalDate plannedSendDate) {
}
