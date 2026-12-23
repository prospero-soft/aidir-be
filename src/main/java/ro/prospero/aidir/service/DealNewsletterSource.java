package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.Result;
import org.jooq.SelectConditionStep;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.DealPayload.Offer;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.FacetCount;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterSourceQuery;
import ro.prospero.aidir.jooq.generated.tables.records.DealPlacementRecord;
import ro.prospero.aidir.jooq.generated.tables.records.DealRecord;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.DEAL;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL_PLACEMENT;

/**
 * Approved deals, which can be picked while one of their placements is running or still to come. A deal runs
 * from its earliest placement's start to its latest's end, and links to where its first placement sends the
 * reader, since a deal has no page of its own.
 */
@Component
public class DealNewsletterSource implements NewsletterContentSource {
    private static final List<NewsletterFacet> FACETS = List.of(
            new NewsletterFacet("category", DEAL.CATEGORY::in, DealNewsletterSource::categoryCounts));

    private final MediaUrls mediaUrls;
    private final DealRows dealRows;

    public DealNewsletterSource(MediaUrls mediaUrls, DealRows dealRows) {
        this.mediaUrls = mediaUrls;
        this.dealRows = dealRows;
    }

    @Override
    public NewsletterContentKind kind() {
        return NewsletterContentKind.DEAL;
    }

    @Override
    public Table<?> table() {
        return DEAL;
    }

    @Override
    public Field<Long> id() {
        return DEAL.ID;
    }

    @Override
    public Field<String> title() {
        return DEAL.PRODUCT_NAME;
    }

    /** A deal goes live when it is approved, though its placements may start later. */
    @Override
    public Field<OffsetDateTime> date() {
        return DEAL.REVIEWED_AT;
    }

    @Override
    public Condition pickable() {
        return DEAL.STATUS.eq(DealStatus.APPROVED.wire())
                          .andExists(placements().and(DEAL_PLACEMENT.END_DATE.ge(DSL.currentLocalDate())));
    }

    @Override
    public Condition text(String query) {
        return DEAL.PRODUCT_NAME.containsIgnoreCase(query)
                                .or(DEAL.BRAND.containsIgnoreCase(query))
                                .or(DEAL.SHORT_DESCRIPTION.containsIgnoreCase(query));
    }

    @Override
    public List<NewsletterFacet> facets() {
        return FACETS;
    }

    /** Among deals that can be picked, running ones have a placement on today and upcoming ones none before it. */
    @Override
    public Condition extra(NewsletterSourceQuery query) {
        Condition condition = DSL.noCondition();
        if (query.dealWindow() != null) {
            Condition started = DEAL_PLACEMENT.START_DATE.le(DSL.currentLocalDate());
            condition = switch (query.dealWindow()) {
                case RUNNING -> condition.andExists(placements().and(started)
                                                                .and(DEAL_PLACEMENT.END_DATE.ge(DSL.currentLocalDate())));
                case UPCOMING -> condition.andNotExists(placements().and(started));
            };
        }
        if (query.minDiscount() != null) {
            condition = condition.andExists(placements().and(DEAL_PLACEMENT.DISCOUNT_PERCENT.ge(query.minDiscount().shortValue())));
        }
        return condition;
    }

    @Override
    public Map<Long, NewsletterContentDTO> resolve(DSLContext ctx, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<DealRecord> rows = ctx.selectFrom(DEAL).where(DEAL.ID.in(ids)).fetch();
        Map<Long, Result<DealPlacementRecord>> placements =
                ctx.selectFrom(DEAL_PLACEMENT)
                   .where(DEAL_PLACEMENT.DEAL_ID.in(ids))
                   .and(DEAL_PLACEMENT.START_DATE.isNotNull())
                   .orderBy(DEAL_PLACEMENT.START_DATE)
                   .fetchGroups(DEAL_PLACEMENT.DEAL_ID);
        LocalDate today = LocalDate.now();
        return rows.stream()
                   .map(row -> {
                       List<DealPlacementRecord> runs = placements.containsKey(row.getId())
                               ? placements.get(row.getId()) : List.of();
                       LocalDate liveFrom = runs.stream().map(DealPlacementRecord::getStartDate)
                                                .min(Comparator.naturalOrder()).orElse(null);
                       LocalDate liveTo = runs.stream().map(DealPlacementRecord::getEndDate)
                                              .max(Comparator.naturalOrder()).orElse(null);
                       String link = runs.stream().map(DealPlacementRecord::getDestinationUrl)
                                         .filter(Objects::nonNull).findFirst().orElse("/deals");
                       Set<String> offers = new LinkedHashSet<>();
                       Set<String> savings = new LinkedHashSet<>();
                       Set<String> dealLabels = new LinkedHashSet<>();
                       for (DealPlacementRecord run : runs) {
                           Offer offer = dealRows.offerOf(run);
                           addIfPresent(offers, DealOfferText.headline(offer));
                           addIfPresent(savings, DealOfferText.saving(offer));
                           addIfPresent(dealLabels, offer.dealLabel());
                       }
                       return new NewsletterContentDTO(NewsletterContentKind.DEAL,
                                                       row.getId(),
                                                       row.getProductName(),
                                                       row.getShortDescription(),
                                                       row.getLogoPath() == null ? null : mediaUrls.publicUrl(row.getLogoPath()),
                                                       link,
                                                       row.getCategory() == null ? List.of() : List.of(row.getCategory()),
                                                       Map.of("offers", List.copyOf(offers),
                                                              "savings", List.copyOf(savings),
                                                              "dealLabels", List.copyOf(dealLabels)),
                                                       row.getReviewedAt(),
                                                       liveFrom,
                                                       liveTo,
                                                       DealStatus.APPROVED.wire().equals(row.getStatus())
                                                       && liveTo != null && !liveTo.isBefore(today));
                   })
                   .collect(Collectors.toMap(NewsletterContentDTO::id, Function.identity()));
    }

    private static void addIfPresent(Set<String> values, String value) {
        if (value != null) {
            values.add(value);
        }
    }

    /** The deal's placements, as a subquery correlated on the deal being filtered. */
    private static SelectConditionStep<Record1<Integer>> placements() {
        return DSL.selectOne().from(DEAL_PLACEMENT).where(DEAL_PLACEMENT.DEAL_ID.eq(DEAL.ID));
    }

    private static List<FacetCount> categoryCounts(DSLContext ctx, Condition condition) {
        return ctx.select(DEAL.CATEGORY, DSL.count())
                  .from(DEAL)
                  .where(condition)
                  .and(DEAL.CATEGORY.isNotNull())
                  .groupBy(DEAL.CATEGORY)
                  .orderBy(DEAL.CATEGORY)
                  .fetch(r -> new FacetCount(r.value1(), r.value2()));
    }
}
