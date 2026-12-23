package ro.prospero.aidir.data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record NewsletterEditionSummaryDTO(long id,
                                          String target,
                                          NewsletterEditionStatus status,
                                          String title,
                                          String subject,
                                          LocalDate plannedSendDate,
                                          Integer issueNumber,
                                          int itemCount,
                                          EditorDTO createdBy,
                                          EditorDTO submittedBy,
                                          OffsetDateTime updatedAt,
                                          OffsetDateTime submittedAt,
                                          OffsetDateTime sentAt) {
}
