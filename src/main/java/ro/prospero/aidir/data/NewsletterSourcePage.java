package ro.prospero.aidir.data;

import java.util.List;
import java.util.Map;

/**
 * One page of the picker. {@code facets} are by parameter name, each counted against every other active filter
 * but not its own, as the directory's sidebar counts them.
 */
public record NewsletterSourcePage(List<NewsletterSourceDTO> items,
                                   long total,
                                   int page,
                                   int size,
                                   Map<String, List<FacetCount>> facets) {
}
