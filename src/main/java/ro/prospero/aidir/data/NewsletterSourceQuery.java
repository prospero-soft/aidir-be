package ro.prospero.aidir.data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A picker request with every parameter defaulted and clamped. {@code filters} holds the facet selections by
 * parameter name; which names count depends on the kind, so any other parameter is simply never asked for.
 * {@code newWithinDays} keeps what went live on the site in the last that many days, {@code restDays} leaves
 * out what this newsletter featured in that many, and {@code hideInLibrary} what its library already holds.
 * {@code dealWindow} and {@code minDiscount} narrow deals only.
 */
public record NewsletterSourceQuery(NewsletterContentKind kind,
                                    String query,
                                    Map<String, List<String>> filters,
                                    Integer newWithinDays,
                                    NewsletterSourceSort sort,
                                    boolean hideInLibrary,
                                    Integer restDays,
                                    NewsletterDealWindow dealWindow,
                                    Integer minDiscount,
                                    int page,
                                    int size) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 50;

    /** The request's own parameters, which arrive in the same map as the facet selections. */
    private static final Set<String> NOT_FILTERS = Set.of("kind", "q", "new", "sort", "hideInLibrary", "restDays",
                                                          "window", "minDiscount", "page", "size");

    /** @param params the request's parameters, of which every one not named for something else is a facet selection */
    public static NewsletterSourceQuery of(NewsletterContentKind kind,
                                           String query,
                                           Map<String, List<String>> params,
                                           Integer newWithinDays,
                                           NewsletterSourceSort sort,
                                           Boolean hideInLibrary,
                                           Integer restDays,
                                           NewsletterDealWindow dealWindow,
                                           Integer minDiscount,
                                           Integer page,
                                           Integer size) {
        Map<String, List<String>> filters = new LinkedHashMap<>();
        if (params != null) {
            params.forEach((name, values) -> {
                List<String> cleaned = values == null ? List.of()
                        : values.stream().filter(v -> v != null && !v.isBlank()).map(String::trim).distinct().toList();
                if (!NOT_FILTERS.contains(name) && !cleaned.isEmpty()) {
                    filters.put(name, cleaned);
                }
            });
        }
        return new NewsletterSourceQuery(kind,
                                         query == null || query.isBlank() ? null : query.trim(),
                                         filters,
                                         positiveOrNull(newWithinDays),
                                         sort == null ? NewsletterSourceSort.NEWEST : sort,
                                         hideInLibrary == null || hideInLibrary,
                                         positiveOrNull(restDays),
                                         dealWindow,
                                         minDiscount == null || minDiscount <= 0 ? null : Math.min(minDiscount, 100),
                                         Math.max(0, page == null ? 0 : page),
                                         Math.clamp(size == null ? DEFAULT_SIZE : size, 1, MAX_SIZE));
    }

    public List<String> selected(String param) {
        return filters.getOrDefault(param, List.of());
    }

    public int offset() {
        return page * size;
    }

    private static Integer positiveOrNull(Integer value) {
        return value == null || value <= 0 ? null : value;
    }
}
