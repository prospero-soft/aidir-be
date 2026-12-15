package ro.prospero.aidir.data;

import java.time.LocalDate;
import java.util.List;

/**
 * A slot's days in one scope, for the admin calendar. {@code positions} and {@code sharesPerPosition} are the
 * slot's; each day has its own positions, and {@code taken} counts the shares that firm and held bookings
 * have on it, so a day holds {@code positions * sharesPerPosition} and is full when {@code taken} reaches that.
 */
public record PromoCalendarDTO(String slot, String scope, int positions, int sharesPerPosition, List<Day> days) {

    public record Day(LocalDate date, int positions, int taken) {
    }
}
