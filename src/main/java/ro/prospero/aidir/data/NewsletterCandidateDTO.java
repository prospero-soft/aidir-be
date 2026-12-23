package ro.prospero.aidir.data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

/** {@code scores} are by dimension code, and leave out the dimensions not scored yet. */
public record NewsletterCandidateDTO(long id,
                                     String target,
                                     NewsletterContentDTO content,
                                     Map<String, Integer> scores,
                                     BigDecimal compositeScore,
                                     String note,
                                     NewsletterFeatureDTO inTarget,
                                     NewsletterFeatureDTO anyTarget,
                                     String addedBy,
                                     OffsetDateTime addedAt) {
}
