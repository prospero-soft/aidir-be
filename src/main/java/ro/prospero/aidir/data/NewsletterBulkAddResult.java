package ro.prospero.aidir.data;

import java.util.List;

/** {@code skipped} says, for each item not added, why: already in the library, no longer live, or not found. */
public record NewsletterBulkAddResult(List<NewsletterCandidateDTO> added, List<String> skipped) {
}
