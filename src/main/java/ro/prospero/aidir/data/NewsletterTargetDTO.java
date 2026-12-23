package ro.prospero.aidir.data;

import java.math.BigDecimal;
import java.util.List;

/**
 * A newsletter with its template and how its library is scored. {@code dimensions} lists every scoring dimension,
 * with the target's weight for each; one weighted zero is shown but does not count towards the composite.
 * Mirrors NewsletterTarget in aidir-fe (src/types/newsletter.ts).
 */
public record NewsletterTargetDTO(String code,
                                  String label,
                                  String description,
                                  List<NewsletterContentKind> kinds,
                                  List<Section> sections,
                                  List<Dimension> dimensions) {

    /** {@code kind} and {@code maxItems} are set for a content section, {@code maxCharacters} for an editorial one. */
    public record Section(String code,
                          String label,
                          NewsletterSectionType type,
                          NewsletterContentKind kind,
                          Integer maxItems,
                          Integer maxCharacters,
                          boolean required) {
    }

    public record Dimension(String code, String label, String description, BigDecimal weight) {
    }
}
