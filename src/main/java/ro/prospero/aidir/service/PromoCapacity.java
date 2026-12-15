package ro.prospero.aidir.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Whether a buyer can have room in a slot over a run of days, given the bookings that are live there. Each
 * day is counted on its own, in shares: a day's capacity is its positions times the slot's shares per
 * position, and a booking takes its shares on every day of its run. So a run fits as long as no day of it
 * would overflow: positions are not numbered, and nothing makes a booking keep the same one throughout.
 */
public final class PromoCapacity {
    private PromoCapacity() {
    }

    /** A day of a live booking: firm, or held by a hold that has not lapsed. */
    public record BookedDay(LocalDate day, long accountId, int shares, boolean firm) {
    }

    public sealed interface Verdict {
        record Ok() implements Verdict {
        }

        /** There are not shares enough left on these days. */
        record Full(List<LocalDate> days) implements Verdict {
        }

        /** The buyer already has a booking in the slot on these days, and one position per day is its limit. */
        record AlreadyHas(List<LocalDate> days) implements Verdict {
        }
    }

    /** The shares booked on each day of {@code [from, to]}, including the days nothing is. */
    public static Map<LocalDate, Integer> occupancy(List<BookedDay> booked, LocalDate from, LocalDate to) {
        Map<LocalDate, Integer> shares = new TreeMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            shares.put(day, 0);
        }
        for (BookedDay bookedDay : booked) {
            shares.computeIfPresent(bookedDay.day(), (day, sum) -> sum + bookedDay.shares());
        }
        return shares;
    }

    /**
     * The buyer's own bookings are never counted against it, but any of them in the run is refused before
     * fullness is looked at: it would be a second position. Callers delete the buyer's held bookings they
     * are replacing before asking.
     *
     * @param capacity the shares each day of the run holds; a closed day holds none
     * @param shares   what the buyer wants on each day
     */
    public static Verdict verdict(Map<LocalDate, Integer> capacity, List<BookedDay> booked, long buyer, int shares,
                                  LocalDate from, LocalDate to) {
        List<LocalDate> ownDays = booked.stream()
                                        .filter(bookedDay -> bookedDay.accountId() == buyer)
                                        .map(BookedDay::day)
                                        .filter(day -> !day.isBefore(from) && !day.isAfter(to))
                                        .distinct()
                                        .sorted()
                                        .toList();
        if (!ownDays.isEmpty()) {
            return new Verdict.AlreadyHas(ownDays);
        }

        List<LocalDate> fullDays = new ArrayList<>();
        occupancy(booked.stream().filter(bookedDay -> bookedDay.accountId() != buyer).toList(), from, to)
                .forEach((day, taken) -> {
                    if (taken + shares > capacity.getOrDefault(day, 0)) {
                        fullDays.add(day);
                    }
                });
        return fullDays.isEmpty() ? new Verdict.Ok() : new Verdict.Full(fullDays);
    }
}
