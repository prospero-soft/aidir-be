package ro.prospero.aidir.data;

/**
 * Something a vendor buys into a promo slot: a deal {@link Placement} or a {@link ToolPlacement}. The slot
 * hold and booking code works on either, by its wire id.
 */
public interface PromoPlacement {
    String wire();
}
