package ro.prospero.aidir.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Optional;

/**
 * The {@code tool_placement_kind} vocabulary, with the ids the tool promotion form uses. Every one is sold
 * from a promo slot of its own, so every one is held and booked.
 */
public enum ToolPlacement implements PromoPlacement {
    HOME_DIRECTORY("home-directory"),
    FEATURED_TOOLS("featured-tools"),
    BROWSE_SPONSORED("browse-sponsored"),
    BROWSE_CATEGORY("browse-category"),
    SPOTLIGHT("spotlight");

    private final String wire;

    ToolPlacement(String wire) {
        this.wire = wire;
    }

    @Override
    @JsonValue public String wire() { return wire; }

    public static Optional<ToolPlacement> find(String v) {
        for (ToolPlacement p : values()) if (p.wire.equals(v)) return Optional.of(p);
        return Optional.empty();
    }

    @JsonCreator
    public static ToolPlacement fromWire(String v) {
        return find(v).orElseThrow(() -> new IllegalArgumentException("Unknown tool placement: " + v));
    }
}
