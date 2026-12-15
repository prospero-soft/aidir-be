package ro.prospero.aidir.service;

import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot;

import java.util.Optional;

/**
 * Which promo slot each deal placement sells, and the slot's scope for a deal. The placements with no limit
 * - the standard listing, and the sidebar until it is given one - have no slot, so nothing holds or books
 * them.
 */
public final class DealSlots {
    private DealSlots() {
    }

    public static Optional<PromoSlot> slotOf(Placement placement) {
        return Optional.ofNullable(switch (placement) {
            case BANNER -> PromoSlot.PROMO_BAR;
            case HOMEPAGE -> PromoSlot.HOME_FEATURED_DEALS;
            case SPOTLIGHTS -> PromoSlot.DEALS_SPOTLIGHT;
            case TOP_CATEGORY -> PromoSlot.DEALS_TOP_CATEGORY;
            case SIDEBAR, STANDARD_LISTING -> null;
        });
    }

    /** @param category the deal's category; only read by a slot split by category, which needs one */
    public static String scopeOf(PromoSlot slot, String category) {
        return slot.scopeOf(category);
    }
}
