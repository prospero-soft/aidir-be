package ro.prospero.aidir.data;

import java.time.OffsetDateTime;

/** How often content has gone out in sent editions, and how many open editions list it now. */
public record NewsletterFeatureDTO(OffsetDateTime lastFeaturedAt, long featuredCount, long plannedCount) {
    public static final NewsletterFeatureDTO NONE = new NewsletterFeatureDTO(null, 0, 0);
}
