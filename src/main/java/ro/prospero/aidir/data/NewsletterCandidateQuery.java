package ro.prospero.aidir.data;

/**
 * A library request with every parameter defaulted and clamped. {@code restDays} leaves out what was featured in
 * the last that many days, and {@code hidePlanned} what an open edition already lists; both, like
 * {@code featured}, count the editions {@code scope} says. A null {@code kind} or {@code minScore} filters nothing.
 */
public record NewsletterCandidateQuery(NewsletterContentKind kind,
                                       String query,
                                       NewsletterFeaturedFilter featured,
                                       Integer restDays,
                                       NewsletterFeatureScope scope,
                                       boolean hidePlanned,
                                       Integer minScore,
                                       NewsletterCandidateSort sort,
                                       int page,
                                       int size) {

    public static final int DEFAULT_SIZE = 25;
    public static final int MAX_SIZE = 100;

    public static NewsletterCandidateQuery of(NewsletterContentKind kind,
                                              String query,
                                              NewsletterFeaturedFilter featured,
                                              Integer restDays,
                                              NewsletterFeatureScope scope,
                                              Boolean hidePlanned,
                                              Integer minScore,
                                              NewsletterCandidateSort sort,
                                              Integer page,
                                              Integer size) {
        return new NewsletterCandidateQuery(kind,
                                            query == null || query.isBlank() ? null : query.trim(),
                                            featured == null ? NewsletterFeaturedFilter.ANY : featured,
                                            restDays == null || restDays <= 0 ? null : restDays,
                                            scope == null ? NewsletterFeatureScope.TARGET : scope,
                                            Boolean.TRUE.equals(hidePlanned),
                                            minScore == null ? null : Math.clamp(minScore, 0, 100),
                                            sort == null ? NewsletterCandidateSort.SCORE : sort,
                                            Math.max(0, page == null ? 0 : page),
                                            Math.clamp(size == null ? DEFAULT_SIZE : size, 1, MAX_SIZE));
    }

    public int offset() {
        return page * size;
    }
}
