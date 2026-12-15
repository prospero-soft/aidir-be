package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import ro.prospero.aidir.data.DealDTO;
import ro.prospero.aidir.data.DealPayload.PlacementContent;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.JsonbArrays;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.PublicDealDTO;
import ro.prospero.aidir.data.PublicDealSlotsDTO;
import ro.prospero.aidir.service.PromoBookingService.Capacity;
import ro.prospero.aidir.service.PromoBookingService.SlotRun;
import ro.prospero.aidir.service.PromoBookingService.SlotSize;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.DEAL;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL_PLACEMENT;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_BOOKING;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL;

/**
 * The deals the public site shows: approved, from a vendor with a published tool. The directory lists every
 * deal with a placement whose run includes today; the promo slots show the deals booked into them today.
 */
@Service
public class PublicDealService {
    /** In order of preference: a deal running in several shows the content of the first of them. */
    private static final List<Placement> LISTED = List.of(Placement.TOP_CATEGORY, Placement.HOMEPAGE,
                                                          Placement.SPOTLIGHTS, Placement.BANNER,
                                                          Placement.SIDEBAR, Placement.STANDARD_LISTING);
    /** The slots the site fills from deals on every page that has them. The top of a category is an order. */
    private static final List<PromoSlot> FED = List.of(PromoSlot.PROMO_BAR, PromoSlot.HOME_FEATURED_DEALS,
                                                       PromoSlot.DEALS_SPOTLIGHT);
    private static final String FREE_PLAN = "free";

    private final DSLContext dslContext;
    private final DealRows dealRows;
    private final SubscriptionService subscriptionService;
    private final PromoBookingService promoBookings;

    public PublicDealService(DSLContext dslContext, DealRows dealRows, SubscriptionService subscriptionService,
                             PromoBookingService promoBookings) {
        this.dslContext = dslContext;
        this.dealRows = dealRows;
        this.subscriptionService = subscriptionService;
        this.promoBookings = promoBookings;
    }

    // todo: page this once there are more running deals than one response should carry; the directory
    //  filters and pages on the client for now
    public List<PublicDealDTO> listRunning() {
        LocalDate today = LocalDate.now();
        var running = dslContext.select(DEAL_PLACEMENT.DEAL_ID)
                                .from(DEAL_PLACEMENT)
                                .where(DEAL_PLACEMENT.START_DATE.le(today))
                                .and(DEAL_PLACEMENT.END_DATE.ge(today));
        List<DealRows.StoredDeal> deals = dealRows.read(dslContext,
                                                        DEAL.STATUS.eq(DealStatus.APPROVED.wire())
                                                                   .and(DEAL.ID.in(running)),
                                                        DEAL.REVIEWED_AT.desc());
        Vendors vendors = vendorsOf(deals);

        List<PublicDealDTO> cards = new ArrayList<>();
        for (DealRows.StoredDeal stored : deals) {
            ToolAttributes tool = vendors.tools().get(stored.accountId());
            if (tool == null) {
                continue;
            }
            listedContent(stored.deal().perPlacement(), today)
                    .ifPresent(listed -> cards.add(toCard(stored.deal(), listed, vendors.verified(stored.accountId()),
                                                          tool)));
        }
        return cards;
    }

    /**
     * The firm bookings running today that are shown this quarter-hour, read from the slots rather than from
     * the deals' schedules, so a slot only ever shows what was booked into it.
     */
    public PublicDealSlotsDTO slots() {
        LocalDate today = LocalDate.now();
        List<SlotEntry> booked = dslContext.select(PROMO_BOOKING.SLOT, PROMO_BOOKING.DEAL_ID, PROMO_BOOKING.PLACEMENT,
                                                   PROMO_BOOKING.SHARES)
                                           .from(PROMO_BOOKING)
                                           .join(DEAL).on(DEAL.ID.eq(PROMO_BOOKING.DEAL_ID))
                                           .where(PROMO_BOOKING.HOLD_ID.isNull())
                                           .and(PROMO_BOOKING.SLOT.in(FED.stream().map(PromoSlot::code).toList()))
                                           .and(PROMO_BOOKING.START_DATE.le(today))
                                           .and(PROMO_BOOKING.END_DATE.ge(today))
                                           .and(DEAL.STATUS.eq(DealStatus.APPROVED.wire()))
                                           .orderBy(PROMO_BOOKING.ID)
                                           .fetch(row -> new SlotEntry(PromoSlot.fromCode(row.get(PROMO_BOOKING.SLOT)),
                                                                       row.get(PROMO_BOOKING.DEAL_ID),
                                                                       Placement.fromWire(row.get(PROMO_BOOKING.PLACEMENT)),
                                                                       row.get(PROMO_BOOKING.SHARES)));
        if (booked.isEmpty()) {
            return new PublicDealSlotsDTO(List.of(), List.of(), List.of());
        }

        List<DealRows.StoredDeal> deals = dealRows.read(dslContext,
                                                        DEAL.ID.in(booked.stream().map(SlotEntry::dealId).toList()));
        Map<Long, DealRows.StoredDeal> byId = deals.stream().collect(
                Collectors.toMap(stored -> stored.deal().id(), Function.identity()));
        Vendors vendors = vendorsOf(deals);
        Set<Long> listable = deals.stream()
                                  .filter(stored -> vendors.tools().containsKey(stored.accountId()))
                                  .map(stored -> stored.deal().id())
                                  .collect(Collectors.toSet());

        Map<PromoSlot, SlotSize> sizes = new EnumMap<>(PromoSlot.class);
        for (PromoSlot slot : FED) {
            Capacity capacity = promoBookings.capacity(dslContext, new SlotRun(slot, slot.scopeOf(null), today, today));
            sizes.put(slot, new SlotSize(capacity.positionsOn(today), capacity.sharesPerPosition()));
        }
        Map<PromoSlot, List<SlotEntry>> filled = slotEntries(booked, listable, sizes,
                                                             PromoRotation.turnOf(LocalTime.now()));
        Function<PromoSlot, List<PublicDealDTO>> cardsIn = slot -> filled.get(slot).stream().map(entry -> {
            DealRows.StoredDeal stored = byId.get(entry.dealId());
            PlacementContent content = stored.deal().perPlacement().get(entry.placement().wire());
            return toCard(stored.deal(), new Listed(entry.placement(), content),
                          vendors.verified(stored.accountId()), vendors.tools().get(stored.accountId()));
        }).toList();
        return new PublicDealSlotsDTO(cardsIn.apply(PromoSlot.PROMO_BAR),
                                      cardsIn.apply(PromoSlot.HOME_FEATURED_DEALS),
                                      cardsIn.apply(PromoSlot.DEALS_SPOTLIGHT));
    }

    /**
     * The bookings each slot shows in the turn, leaving out deals the site cannot list: the rest share the
     * day's positions as {@link PromoRotation} deals them out, in the order of their positions.
     *
     * @param today each slot's positions today and its shares per position
     */
    static Map<PromoSlot, List<SlotEntry>> slotEntries(List<SlotEntry> booked, Set<Long> listable,
                                                       Map<PromoSlot, SlotSize> today, int turn) {
        Map<PromoSlot, List<SlotEntry>> filled = new EnumMap<>(PromoSlot.class);
        for (PromoSlot slot : FED) {
            List<SlotEntry> entries = booked.stream()
                                            .filter(entry -> entry.slot() == slot && listable.contains(entry.dealId()))
                                            .toList();
            SlotSize size = today.get(slot);
            filled.put(slot, PromoRotation.shown(entries.stream().map(SlotEntry::shares).toList(), size.sharesPerPosition(),
                                                 size.positions(), turn)
                                          .stream()
                                          .map(entries::get)
                                          .toList());
        }
        return filled;
    }

    record SlotEntry(PromoSlot slot, long dealId, Placement placement, int shares) {
    }

    /** The plan and tool of every vendor behind the deals, looked up once for all of them. */
    private Vendors vendorsOf(List<DealRows.StoredDeal> deals) {
        Set<Long> accounts = Set.copyOf(deals.stream().map(DealRows.StoredDeal::accountId).toList());
        return new Vendors(subscriptionService.currentPlanNames(accounts), publishedTools(accounts));
    }

    private record Vendors(Map<Long, String> plans, Map<Long, ToolAttributes> tools) {
        boolean verified(long accountId) {
            String plan = plans.get(accountId);
            return plan != null && !FREE_PLAN.equals(plan);
        }
    }

    /** A vendor has one tool for now; should there be several, the newest answers, as on the vendor's dashboard. */
    private Map<Long, ToolAttributes> publishedTools(Set<Long> accounts) {
        Map<Long, ToolAttributes> tools = new HashMap<>();
        dslContext.select(TOOL.ACCOUNT_ID, TOOL.PRICING_MODELS, TOOL.TARGET_USERS, TOOL.INTEGRATIONS)
                  .from(TOOL)
                  .where(TOOL.ACCOUNT_ID.in(accounts))
                  .and(TOOL.PUBLISHED.isTrue())
                  .orderBy(TOOL.APPROVED_AT.desc(), TOOL.ID.desc())
                  .forEach(row -> tools.putIfAbsent(
                          row.get(TOOL.ACCOUNT_ID),
                          new ToolAttributes(paymentTypes(JsonbArrays.readStringArray(row.get(TOOL.PRICING_MODELS))),
                                             JsonbArrays.readStringArray(row.get(TOOL.TARGET_USERS)),
                                             JsonbArrays.readStringArray(row.get(TOOL.INTEGRATIONS)))));
        return tools;
    }

    /** The stored models also mark a tool offering a trial, which is not a way of paying for it. */
    private static List<String> paymentTypes(List<String> models) {
        return models.stream().filter(model -> !ToolPricing.FREE_TRIAL.equals(model)).toList();
    }

    static Optional<Listed> listedContent(Map<String, PlacementContent> perPlacement, LocalDate today) {
        for (Placement placement : LISTED) {
            PlacementContent content = perPlacement.get(placement.wire());
            if (content != null && runsOn(content, today)) {
                return Optional.of(new Listed(placement, content));
            }
        }
        return Optional.empty();
    }

    /** The same inclusive end as the deal_placement.end_date column. */
    private static boolean runsOn(PlacementContent content, LocalDate day) {
        LocalDate start = content.schedule().startDate();
        Integer days = content.schedule().durationDays();
        return start != null && days != null && !day.isBefore(start) && !day.isAfter(start.plusDays(days - 1));
    }

    private static PublicDealDTO toCard(DealDTO deal, Listed listed, boolean verified, ToolAttributes tool) {
        PlacementContent content = listed.content();
        LocalDate start = content.schedule().startDate();
        return new PublicDealDTO(deal.id(),
                                 listed.placement(),
                                 deal.productName(),
                                 deal.brand(),
                                 deal.description(),
                                 deal.category(),
                                 deal.logoUrl(),
                                 content.offer(),
                                 content.info(),
                                 start,
                                 start.plusDays(content.schedule().durationDays() - 1),
                                 verified,
                                 tool.pricingModels(),
                                 tool.targetUsers(),
                                 tool.integrations());
    }

    record Listed(Placement placement, PlacementContent content) {
    }

    private record ToolAttributes(List<String> pricingModels, List<String> targetUsers, List<String> integrations) {
    }
}
