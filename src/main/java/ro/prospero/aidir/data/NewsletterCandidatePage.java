package ro.prospero.aidir.data;

import java.util.List;

public record NewsletterCandidatePage(List<NewsletterCandidateDTO> items, long total, int page, int size) {
}
