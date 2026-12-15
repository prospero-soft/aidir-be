package ro.prospero.aidir.data;

import com.fasterxml.jackson.annotation.JsonValue;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * What a hold request got. Each placement is held or not on its own: one that is full does not cost the
 * others theirs. {@code expiresInSeconds} is there so the form can count down without trusting its own
 * clock to agree with ours; both are null when nothing is held. {@code capped} means renewing the hold no
 * longer extends it. Mirrors SlotHold in aidir-fe (src/types/dealSlots.ts).
 */
public record SlotHoldDTO<P extends PromoPlacement>(OffsetDateTime expiresAt,
                                                    Long expiresInSeconds,
                                                    boolean capped,
                                                    List<ItemStatus<P>> items) {

    /** Nothing is held: there is no hold to count down, only the reasons each placement was not held. */
    public static <P extends PromoPlacement> SlotHoldDTO<P> nothingHeld(List<ItemStatus<P>> items) {
        return new SlotHoldDTO<>(null, null, false, items);
    }

    /** {@code days} are the days that stand in the way, for a placement that is not held. */
    public record ItemStatus<P extends PromoPlacement>(P placement, Status status, List<LocalDate> days) {
    }

    public enum Status {
        HELD("held"),
        /** Every position is taken on some of the days. */
        FULL("full"),
        /** The vendor already has a booking in the slot on some of the days. */
        ALREADY_HAS("already-has");

        private final String wire;

        Status(String wire) {
            this.wire = wire;
        }

        @JsonValue public String wire() { return wire; }
    }
}
