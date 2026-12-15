package ro.prospero.aidir.data;

import java.time.LocalDate;
import java.util.List;

/**
 * How booked a placement's slot is over a range, for a purchase form's date picker. {@code positions} is what
 * a day has unless it says otherwise, and a position is sold in {@code sharesPerPosition} shares; everything
 * else is counted in those shares. Only the days with something to say are listed: a day missing from
 * {@code days} has its {@code positions} and every share of them free. A day's {@code positions} can differ
 * (0 is closed), and its {@code remaining} shares leave out the vendor's own held bookings, which its next
 * request would replace; {@code alreadyHas} marks a day the vendor has already booked the slot. Mirrors
 * SlotAvailability in aidir-fe (src/types/dealSlots.ts).
 */
public record SlotAvailabilityDTO<P extends PromoPlacement>(P placement, int positions, int sharesPerPosition,
                                                             List<Day> days) {

    public record Day(LocalDate date, int positions, int remaining, boolean alreadyHas) {
    }
}
