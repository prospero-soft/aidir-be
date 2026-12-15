package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.service.PromoCapacity.BookedDay;
import ro.prospero.aidir.service.PromoCapacity.Verdict;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class PromoCapacityTest {
    private static final LocalDate DAY = LocalDate.of(2026, 10, 12);
    private static final LocalDate WEEK_END = DAY.plusDays(6);
    private static final long ME = 1L;

    /** A firm booking's days, one share each. */
    private static List<BookedDay> booked(long accountId, LocalDate start, LocalDate end) {
        return booked(accountId, start, end, 1);
    }

    private static List<BookedDay> booked(long accountId, LocalDate start, LocalDate end, int shares) {
        List<BookedDay> days = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            days.add(new BookedDay(day, accountId, shares, true));
        }
        return days;
    }

    @SafeVarargs
    private static List<BookedDay> live(List<BookedDay>... bookings) {
        return List.of(bookings).stream().flatMap(List::stream).toList();
    }

    /** Every day around the week with the same capacity, in shares. */
    private static Map<LocalDate, Integer> capacity(int shares) {
        Map<LocalDate, Integer> capacity = new TreeMap<>();
        for (LocalDate day = DAY.minusDays(7); !day.isAfter(DAY.plusDays(14)); day = day.plusDays(1)) {
            capacity.put(day, shares);
        }
        return capacity;
    }

    @Test
    void bothEndsOfABookingCount() {
        var counts = PromoCapacity.occupancy(booked(2, DAY.plusDays(1), DAY.plusDays(2)), DAY, DAY.plusDays(3));

        assertThat(counts.values()).containsExactly(0, 1, 1, 0);
    }

    @Test
    void aRunIsRefusedOnlyOnTheDaysThatAreFull() {
        Verdict verdict = PromoCapacity.verdict(capacity(1), booked(2, DAY.plusDays(3), DAY.plusDays(3)), ME, 1, DAY,
                                                WEEK_END);

        assertThat(verdict).isEqualTo(new Verdict.Full(List.of(DAY.plusDays(3))));
    }

    @Test
    void aRunFitsWhileAPositionIsLeftOnEveryDay() {
        List<BookedDay> live = live(booked(2, DAY, WEEK_END), booked(3, DAY, WEEK_END),
                                booked(4, DAY.plusDays(2), DAY.plusDays(9)));

        assertThat(PromoCapacity.verdict(capacity(4), live, ME, 1, DAY, WEEK_END)).isEqualTo(new Verdict.Ok());
    }

    @Test
    void positionsAreNotNumberedSoTheFreeDaysOfDifferentOnesAddUp() {
        // Neither position is free all week, but on every day one of them is.
        List<BookedDay> live = live(booked(2, DAY, DAY.plusDays(2)), booked(3, DAY.plusDays(4), WEEK_END));

        assertThat(PromoCapacity.verdict(capacity(2), live, ME, 1, DAY, WEEK_END)).isEqualTo(new Verdict.Ok());
    }

    @Test
    void theBuyersOwnBookingIsRefusedBeforeFullnessIsLookedAt() {
        List<BookedDay> live = live(booked(ME, DAY.plusDays(5), DAY.plusDays(8)), booked(2, DAY, WEEK_END));

        Verdict verdict = PromoCapacity.verdict(capacity(1), live, ME, 1, DAY, WEEK_END);

        assertThat(verdict).isEqualTo(new Verdict.AlreadyHas(List.of(DAY.plusDays(5), WEEK_END)));
    }

    @Test
    void runsThatOnlyTouchEndToEndDoNotClash() {
        List<BookedDay> live = live(booked(2, DAY.minusDays(7), DAY.minusDays(1)), booked(3, DAY.plusDays(7),
                                                                                      DAY.plusDays(13)));

        assertThat(PromoCapacity.verdict(capacity(1), live, ME, 1, DAY, WEEK_END)).isEqualTo(new Verdict.Ok());
    }

    @Test
    void sharesAddUpToAPositionAndNoFurther() {
        // One position in quarters: a half and a quarter are taken, so a quarter fits and a half does not.
        List<BookedDay> live = live(booked(2, DAY, WEEK_END, 2), booked(3, DAY, WEEK_END, 1));

        assertThat(PromoCapacity.verdict(capacity(4), live, ME, 1, DAY, WEEK_END)).isEqualTo(new Verdict.Ok());
        assertThat(PromoCapacity.verdict(capacity(4), live, ME, 2, DAY, WEEK_END)).isInstanceOf(Verdict.Full.class);
    }

    @Test
    void aClosedDayRefusesEveryRunThroughIt() {
        Map<LocalDate, Integer> capacity = capacity(3);
        capacity.put(DAY.plusDays(2), 0);

        Verdict verdict = PromoCapacity.verdict(capacity, List.of(), ME, 1, DAY, WEEK_END);

        assertThat(verdict).isEqualTo(new Verdict.Full(List.of(DAY.plusDays(2))));
    }
}
