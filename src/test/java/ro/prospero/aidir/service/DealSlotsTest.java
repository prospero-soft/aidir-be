package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DealSlotsTest {

    @Test
    void theLimitedPlacementsEachSellASlot() {
        assertThat(DealSlots.slotOf(Placement.BANNER)).contains(PromoSlot.PROMO_BAR);
        assertThat(DealSlots.slotOf(Placement.HOMEPAGE)).contains(PromoSlot.HOME_FEATURED_DEALS);
        assertThat(DealSlots.slotOf(Placement.SPOTLIGHTS)).contains(PromoSlot.DEALS_SPOTLIGHT);
        assertThat(DealSlots.slotOf(Placement.TOP_CATEGORY)).contains(PromoSlot.DEALS_TOP_CATEGORY);
    }

    @Test
    void thePlacementsWithNoLimitHaveNoSlot() {
        assertThat(DealSlots.slotOf(Placement.STANDARD_LISTING)).isEmpty();
        assertThat(DealSlots.slotOf(Placement.SIDEBAR)).isEmpty();
    }

    @Test
    void theTopOfACategoryIsACalendarPerCategory() {
        assertThat(DealSlots.scopeOf(PromoSlot.DEALS_TOP_CATEGORY, "Coding")).isEqualTo("Coding");
        assertThatThrownBy(() -> DealSlots.scopeOf(PromoSlot.DEALS_TOP_CATEGORY, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theOtherSlotsHaveOneCalendarWhateverTheCategory() {
        assertThat(DealSlots.scopeOf(PromoSlot.PROMO_BAR, "Coding")).isEmpty();
        assertThat(DealSlots.scopeOf(PromoSlot.HOME_FEATURED_DEALS, null)).isEmpty();
    }
}
