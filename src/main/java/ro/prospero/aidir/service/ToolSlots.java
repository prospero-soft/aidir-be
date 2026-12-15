package ro.prospero.aidir.service;

import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.ToolPlacement;

/** Which promo slot each tool placement sells. Every tool placement has one; none is shared with a deal. */
public final class ToolSlots {
    private ToolSlots() {
    }

    public static PromoSlot slotOf(ToolPlacement placement) {
        return switch (placement) {
            case HOME_DIRECTORY -> PromoSlot.HOME_DIRECTORY;
            case FEATURED_TOOLS -> PromoSlot.TOOL_FEATURED;
            case BROWSE_SPONSORED -> PromoSlot.BROWSE_SPONSORED;
            case BROWSE_CATEGORY -> PromoSlot.BROWSE_TOP_CATEGORY;
            case SPOTLIGHT -> PromoSlot.TOOL_SPOTLIGHT;
        };
    }
}
