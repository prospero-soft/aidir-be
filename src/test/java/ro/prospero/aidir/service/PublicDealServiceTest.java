package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.DealPayload.Info;
import ro.prospero.aidir.data.DealPayload.Offer;
import ro.prospero.aidir.data.DealPayload.PlacementContent;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.service.PromoBookingService.SlotSize;
import ro.prospero.aidir.service.PublicDealService.SlotEntry;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PublicDealServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 12);
    private static final Offer OFFER = new Offer(null, null, null, null, null, null, null, null, null, null, null,
                                                 null, null, null, null, null, null);

    private static PlacementContent runningFrom(LocalDate start) {
        return new PlacementContent(new Schedule(7, start, null), new Info(null, null), OFFER);
    }

    @Test
    void everyPlacementListsTheDealOnItsOwn() {
        for (Placement placement : Placement.values()) {
            var listed = PublicDealService.listedContent(Map.of(placement.wire(), runningFrom(TODAY)), TODAY);

            assertThat(listed).isPresent();
            assertThat(listed.get().placement()).isEqualTo(placement);
        }
    }

    @Test
    void aDealInSeveralPlacementsShowsTheMostPreferred() {
        List<Placement> preference = List.of(Placement.TOP_CATEGORY, Placement.HOMEPAGE, Placement.SPOTLIGHTS,
                                             Placement.BANNER, Placement.SIDEBAR, Placement.STANDARD_LISTING);
        Map<String, PlacementContent> perPlacement = new HashMap<>();
        Arrays.stream(Placement.values()).forEach(p -> perPlacement.put(p.wire(), runningFrom(TODAY)));

        for (Placement expected : preference) {
            assertThat(PublicDealService.listedContent(perPlacement, TODAY).orElseThrow().placement())
                    .isEqualTo(expected);
            perPlacement.remove(expected.wire());
        }
        assertThat(PublicDealService.listedContent(perPlacement, TODAY)).isEmpty();
    }

    @Test
    void aPreferredPlacementThatIsNotRunningGivesWayToOneThatIs() {
        var listed = PublicDealService.listedContent(
                Map.of(Placement.TOP_CATEGORY.wire(), runningFrom(TODAY.plusDays(1)),
                       Placement.STANDARD_LISTING.wire(), runningFrom(TODAY)),
                TODAY);

        assertThat(listed.orElseThrow().placement()).isEqualTo(Placement.STANDARD_LISTING);
    }

    @Test
    void aPlacementRunsThroughItsLastDayAndNoFurther() {
        LocalDate endsToday = TODAY.minusDays(6);
        LocalDate endedYesterday = TODAY.minusDays(7);

        assertThat(PublicDealService.listedContent(Map.of(Placement.SIDEBAR.wire(), runningFrom(endsToday)), TODAY))
                .isPresent();
        assertThat(PublicDealService.listedContent(Map.of(Placement.SIDEBAR.wire(), runningFrom(endedYesterday)),
                                                   TODAY))
                .isEmpty();
    }

    @Test
    void aPlacementADraftNeverFilledInIsNotListed() {
        PlacementContent blank = new PlacementContent(new Schedule(null, null, null), new Info(null, null), OFFER);

        assertThat(PublicDealService.listedContent(Map.of(Placement.BANNER.wire(), blank), TODAY)).isEmpty();
    }

    private static final Map<PromoSlot, SlotSize> TODAY_SIZES = Map.of(PromoSlot.PROMO_BAR, new SlotSize(1, 1),
                                                                       PromoSlot.HOME_FEATURED_DEALS, new SlotSize(4, 1),
                                                                       PromoSlot.DEALS_SPOTLIGHT, new SlotSize(2, 1));
    private static final int TURN = 30;

    private static SlotEntry entry(PromoSlot slot, long dealId, Placement placement) {
        return new SlotEntry(slot, dealId, placement, 1);
    }

    @Test
    void aDealBookedInSeveralSlotsShowsInEachOfThem() {
        var filled = PublicDealService.slotEntries(
                List.of(entry(PromoSlot.PROMO_BAR, 1, Placement.BANNER),
                        entry(PromoSlot.HOME_FEATURED_DEALS, 1, Placement.HOMEPAGE)),
                Set.of(1L), TODAY_SIZES, TURN);

        assertThat(filled.get(PromoSlot.PROMO_BAR)).extracting(SlotEntry::dealId).containsExactly(1L);
        assertThat(filled.get(PromoSlot.HOME_FEATURED_DEALS)).extracting(SlotEntry::dealId).containsExactly(1L);
        assertThat(filled.get(PromoSlot.DEALS_SPOTLIGHT)).isEmpty();
    }

    @Test
    void aSlotKeepsTheBookingOrderAndNeverShowsMoreThanItHasRoomFor() {
        var filled = PublicDealService.slotEntries(
                List.of(entry(PromoSlot.DEALS_SPOTLIGHT, 3, Placement.SPOTLIGHTS),
                        entry(PromoSlot.DEALS_SPOTLIGHT, 1, Placement.SPOTLIGHTS),
                        entry(PromoSlot.DEALS_SPOTLIGHT, 2, Placement.SPOTLIGHTS)),
                Set.of(1L, 2L, 3L), TODAY_SIZES, TURN);

        assertThat(filled.get(PromoSlot.DEALS_SPOTLIGHT)).extracting(SlotEntry::dealId).containsExactly(3L, 1L);
    }

    @Test
    void aDealTheSiteCannotListLeavesItsPositionToTheNext() {
        var filled = PublicDealService.slotEntries(
                List.of(entry(PromoSlot.PROMO_BAR, 1, Placement.BANNER), entry(PromoSlot.PROMO_BAR, 2, Placement.BANNER)),
                Set.of(2L), TODAY_SIZES, TURN);

        assertThat(filled.get(PromoSlot.PROMO_BAR)).extracting(SlotEntry::dealId).containsExactly(2L);
    }
}
