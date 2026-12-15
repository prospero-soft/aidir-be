package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.PromoPlacement;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.data.SlotAvailabilityDTO;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.SlotHoldDTO.ItemStatus;
import ro.prospero.aidir.data.SlotHoldDTO.Status;
import ro.prospero.aidir.data.SlotHoldRequest;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.service.PromoBookingService.Capacity;
import ro.prospero.aidir.service.PromoBookingService.NewBooking;
import ro.prospero.aidir.service.PromoBookingService.SlotRun;
import ro.prospero.aidir.service.PromoBookingService.SlotSize;
import ro.prospero.aidir.service.PromoBookingService.SubjectBooking;
import ro.prospero.aidir.service.PromoCapacity.BookedDay;
import ro.prospero.aidir.service.PromoCapacity.Verdict;
import ro.prospero.aidir.service.PromoHoldRules.HoldWindow;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static ro.prospero.aidir.jooq.generated.Tables.CATEGORY;

/**
 * One pool's promo slots as a purchase form buys them: which dates a placement can still have, the bookings
 * a form holds while the vendor fills it in, and the firm bookings a submission makes. {@link DealSlotHoldService}
 * and {@link ToolSlotHoldService} each keep one, over their own placements and slots, so the two pools never
 * meet.
 *
 * <p>Each hold request names everything the form wants held, and replaces whatever the hold held before, so
 * changing a date, a duration, the shares or the category frees what the form held, even when the new dates
 * turn out to be taken. Among one vendor's holds the newest request wins, which is what makes a second tab or
 * a reload harmless; a firm booking is never displaced. Submitting does not need the form's hold to still be
 * alive: it books whatever is free.
 */
final class SlotSales<P extends PromoPlacement> {
    /** A little over the furthest a placement can end: a start a year out, plus the longest run the forms offer. */
    static final int MAX_RANGE_DAYS = 460;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    /**
     * The placements of one pool: the slot each sells, if it has one, and what the subject is called in the
     * messages to the vendor - "a deal", "a promotion".
     */
    record Pool<P>(SubjectKind kind, Function<P, Optional<PromoSlot>> slotOf, String subject) {
    }

    /** A placement as the submitted subject schedules it; null {@code shares} is the whole position. */
    record Scheduled<P>(P placement, LocalDate start, Integer durationDays, Integer shares) {
    }

    private final DSLContext dslContext;
    private final PromoBookingService bookings;
    private final Duration holdTtl;
    private final Duration maxHoldLife;
    private final Pool<P> pool;

    SlotSales(DSLContext dslContext, PromoBookingService bookings, Duration holdTtl, Duration maxHoldLife,
              Pool<P> pool) {
        this.dslContext = dslContext;
        this.bookings = bookings;
        this.holdTtl = holdTtl;
        this.maxHoldLife = maxHoldLife;
        this.pool = pool;
    }

    /** A placement the form wants, as the run of its slot's days it needs and the shares it takes on each. */
    private record WantedRun<P>(P placement, SlotRun run, int shares) {
        PromoSlot slot() {
            return run.slot();
        }
    }

    SlotAvailabilityDTO<P> availability(long accountId, P placement, String category, LocalDate from,
                                        LocalDate to) {
        List<String> violations = new ArrayList<>();
        PromoSlot slot = limitedSlotOf(placement, violations);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            violations.add("to: the range must run forwards, over at most " + MAX_RANGE_DAYS + " days");
        }
        String scope = slot == null ? null : scope(slot, placement, category, violations);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Reading the availability failed.", violations);
        }

        OffsetDateTime now = OffsetDateTime.now();
        SlotRun run = new SlotRun(slot, scope, from, to);
        SlotSize size = bookings.sizes(dslContext).get(slot);
        Capacity capacity = bookings.capacity(dslContext, run);
        List<BookedDay> booked = bookings.bookedDays(dslContext, run, now);
        Map<LocalDate, Integer> othersOccupancy = PromoCapacity.occupancy(
                booked.stream().filter(day -> day.accountId() != accountId).toList(), from, to);
        Map<LocalDate, Integer> ownFirmOccupancy = PromoCapacity.occupancy(
                booked.stream().filter(day -> day.accountId() == accountId && day.firm()).toList(), from, to);

        List<SlotAvailabilityDTO.Day> days = new ArrayList<>();
        othersOccupancy.forEach((day, taken) -> {
            int shares = capacity.shares().get(day);
            int remaining = Math.max(0, shares - taken);
            int positions = capacity.positionsOn(day);
            boolean alreadyHas = ownFirmOccupancy.get(day) > 0;
            if (remaining < shares || alreadyHas || positions != size.positions()) {
                days.add(new SlotAvailabilityDTO.Day(day, positions, remaining, alreadyHas));
            }
        });
        return new SlotAvailabilityDTO<>(placement, size.positions(), size.sharesPerPosition(), days);
    }

    /**
     * Holds what the request wants and nothing else: whatever the hold held before is let go first, and an
     * empty request deletes the hold.
     */
    SlotHoldDTO<P> holdOnly(long accountId, UUID holdId, SlotHoldRequest<P> request) {
        List<WantedRun<P>> wanted = toWantedRuns(request);
        if (wanted.isEmpty()) {
            deleteHold(accountId, holdId);
            return SlotHoldDTO.nothingHeld(List.of());
        }

        OffsetDateTime now = OffsetDateTime.now();
        bookings.deleteLapsedHolds(dslContext, now);
        return dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            Map<SlotRun, Capacity> capacities = bookings.lockDays(tx, runsOf(wanted));
            HoldWindow window = bookings.openOrRenewHold(tx, accountId, holdId, now, holdTtl, maxHoldLife)
                                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                                                                                       "No hold " + holdId));
            bookings.deleteHeldBookings(tx, holdId);

            List<ItemStatus<P>> statuses = new ArrayList<>();
            for (WantedRun<P> item : wanted) {
                Verdict verdict = holdIfItFits(tx, item, capacities.get(item.run()), accountId, holdId, now);
                statuses.add(statusOf(item.placement(), verdict));
            }

            if (statuses.stream().noneMatch(status -> status.status() == Status.HELD)) {
                bookings.deleteHold(tx, accountId, holdId);
                return SlotHoldDTO.nothingHeld(statuses);
            }
            return new SlotHoldDTO<>(window.expiresAt(), Duration.between(now, window.expiresAt()).toSeconds(),
                                     window.cappedBy(maxHoldLife), statuses);
        });
    }

    void deleteHold(long accountId, UUID holdId) {
        bookings.deleteHold(dslContext, accountId, holdId);
    }

    /** Holds the item for {@code holdId} if it fits; the hold's own earlier held bookings are already deleted. */
    private Verdict holdIfItFits(DSLContext tx, WantedRun<P> item, Capacity capacity, long accountId, UUID holdId,
                                 OffsetDateTime now) {
        return bookIfItFits(tx, item, capacity, accountId, holdId, null, now);
    }

    /** Books the item firm for {@code subjectId} if it fits. */
    private Verdict bookFirmIfItFits(DSLContext tx, WantedRun<P> item, Capacity capacity, long accountId,
                                     long subjectId, OffsetDateTime now) {
        return bookIfItFits(tx, item, capacity, accountId, null, subjectId, now);
    }

    /**
     * Books the item if every day of its run has its shares left, held by {@code holdId} or firm for
     * {@code subjectId}. The buyer's held bookings over the same days give way first, other than
     * {@code holdId}'s own.
     */
    private Verdict bookIfItFits(DSLContext tx, WantedRun<P> item, Capacity capacity, long accountId, UUID holdId,
                                 Long subjectId, OffsetDateTime now) {
        SlotRun run = item.run();
        bookings.deleteOtherHeldBookings(tx, run, accountId, holdId);
        Verdict verdict = PromoCapacity.verdict(capacity.shares(), bookings.bookedDays(tx, run, now), accountId,
                                                item.shares(), run.from(), run.to());
        if (verdict instanceof Verdict.Ok) {
            bookings.insert(tx, new NewBooking(run.slot(), run.scope(), accountId, run.from(), run.to(),
                                               item.shares(), holdId, subjectId, item.placement()));
        }
        return verdict;
    }

    /**
     * Books the subject's limited placements for good, inside the transaction submitting it. The vendor's held
     * bookings over the same days give way, whichever form they belong to: this subject is what it was holding
     * them for.
     *
     * @param category the subject's category, for the placements split by one; the caller has checked it
     * @return the placements that could not be booked, as submission violations; when there are any, the
     *         caller must roll back, because the others have been booked
     */
    List<String> book(DSLContext tx, long accountId, long subjectId, String category, List<Scheduled<P>> schedules,
                      OffsetDateTime now) {
        Map<PromoSlot, SlotSize> sizes = bookings.sizes(tx);
        List<String> violations = new ArrayList<>();
        List<WantedRun<P>> wanted = new ArrayList<>();
        for (Scheduled<P> scheduled : schedules) {
            pool.slotOf().apply(scheduled.placement()).ifPresent(slot -> {
                if (scheduled.start() != null && scheduled.durationDays() != null) {
                    LocalDate start = scheduled.start();
                    Integer shares = shares(scheduled.placement(), scheduled.shares(), sizes.get(slot), violations);
                    if (shares != null) {
                        wanted.add(new WantedRun<>(scheduled.placement(),
                                                   new SlotRun(slot, slot.scopeOf(category), start,
                                                               start.plusDays(scheduled.durationDays() - 1L)),
                                                   shares));
                    }
                }
            });
        }
        if (!violations.isEmpty() || wanted.isEmpty()) {
            return violations;
        }

        Map<SlotRun, Capacity> capacities = bookings.lockDays(tx, runsOf(wanted));
        for (WantedRun<P> item : wanted) {
            switch (bookFirmIfItFits(tx, item, capacities.get(item.run()), accountId, subjectId, now)) {
                case Verdict.Ok ok -> {
                }
                case Verdict.Full full -> violations.add(
                        "%s.startDate: There's no room left in %s on %s - choose other dates"
                                .formatted(item.placement().wire(), item.slot().noun(), describe(full.days())));
                case Verdict.AlreadyHas alreadyHas -> violations.add(
                        "%s.startDate: You already have %s on %s with another %s"
                                .formatted(item.placement().wire(), item.slot().noun(), describe(alreadyHas.days()),
                                           pool.subject()));
            }
        }
        return violations;
    }

    /**
     * Moves a submitted subject's bookings back by whole days, for development data that is already under way,
     * and says whether they still fit where they landed. The caller rolls back when they do not.
     */
    boolean devShiftBack(DSLContext tx, long subjectId, int daysBack) {
        List<SubjectBooking> booked = bookings.forSubject(tx, pool.kind(), subjectId);
        if (booked.isEmpty()) {
            return true;
        }
        OffsetDateTime now = OffsetDateTime.now();
        Function<SubjectBooking, SlotRun> target = booking -> new SlotRun(booking.slot(), booking.scope(),
                                                                           booking.start().minusDays(daysBack),
                                                                           booking.end().minusDays(daysBack));
        Map<SlotRun, Capacity> capacities = bookings.lockDays(tx, booked.stream().map(target).toList());

        for (SubjectBooking booking : booked) {
            SlotRun run = target.apply(booking);
            bookings.deleteBookedDays(tx, booking.id());
            Verdict verdict = PromoCapacity.verdict(capacities.get(run).shares(), bookings.bookedDays(tx, run, now),
                                                    booking.accountId(), booking.shares(), run.from(), run.to());
            if (!(verdict instanceof Verdict.Ok)) {
                return false;
            }
            bookings.move(tx, booking, run.from(), run.to());
        }
        return true;
    }

    private static <P> List<SlotRun> runsOf(List<WantedRun<P>> wanted) {
        return wanted.stream().map(WantedRun::run).toList();
    }

    /** The request's placements as the runs they want, or a 400 naming what is wrong with it. */
    private List<WantedRun<P>> toWantedRuns(SlotHoldRequest<P> request) {
        List<String> violations = new ArrayList<>();
        Set<P> seen = new HashSet<>();
        List<WantedRun<P>> wanted = new ArrayList<>();
        Map<PromoSlot, SlotSize> sizes = null;
        for (SlotHoldRequest.Item<P> item : request.items()) {
            P placement = item.placement();
            if (!seen.add(placement)) {
                violations.add(placement.wire() + ".placement: asked for twice");
                continue;
            }
            PromoSlot slot = limitedSlotOf(placement, violations);
            String scope = slot == null ? null : scope(slot, placement, request.category(), violations);
            if (scope == null) {
                continue;
            }
            if (sizes == null) {
                sizes = bookings.sizes(dslContext);
            }
            Integer shares = shares(placement, item.shares(), sizes.get(slot), violations);
            if (shares != null) {
                LocalDate start = item.startDate();
                wanted.add(new WantedRun<>(placement,
                                           new SlotRun(slot, scope, start, start.plusDays(item.durationDays() - 1L)),
                                           shares));
            }
        }
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the hold failed.", violations);
        }
        return wanted;
    }

    /** The shares asked for: the whole position when none are named, and never more than one position. */
    private static <P extends PromoPlacement> Integer shares(P placement, Integer shares, SlotSize size,
                                                            List<String> violations) {
        if (shares == null) {
            return size.sharesPerPosition();
        }
        if (shares < 1 || shares > size.sharesPerPosition()) {
            violations.add(size.sharesPerPosition() == 1
                           ? placement.wire() + ".shares: this placement is only sold as a whole position"
                           : "%s.shares: choose between 1 and %d shares of a position"
                                   .formatted(placement.wire(), size.sharesPerPosition()));
            return null;
        }
        return shares;
    }

    /** The slot of a placement sold with a daily limit; a violation for one sold without. */
    private PromoSlot limitedSlotOf(P placement, List<String> violations) {
        Optional<PromoSlot> slot = pool.slotOf().apply(placement);
        if (slot.isEmpty()) {
            violations.add(placement.wire() + ".placement: this placement has no limit, so there is nothing to hold");
        }
        return slot.orElse(null);
    }

    private String scope(PromoSlot slot, P placement, String category, List<String> violations) {
        if (slot.scopeKind() == PromoSlot.ScopeKind.CATEGORY) {
            if (category == null || category.isBlank()) {
                violations.add(placement.wire() + ".category: Choose a category first");
                return null;
            }
            if (!dslContext.fetchExists(CATEGORY, CATEGORY.NAME.eq(category))) {
                violations.add("category: unknown category '" + category + "'");
                return null;
            }
        }
        return slot.scopeOf(category);
    }

    private static <P extends PromoPlacement> ItemStatus<P> statusOf(P placement, Verdict verdict) {
        return switch (verdict) {
            case Verdict.Ok ok -> new ItemStatus<>(placement, Status.HELD, List.of());
            case Verdict.Full full -> new ItemStatus<>(placement, Status.FULL, full.days());
            case Verdict.AlreadyHas alreadyHas -> new ItemStatus<>(placement, Status.ALREADY_HAS, alreadyHas.days());
        };
    }

    /** The first day, and how many more: a run can clash on dozens of them. */
    static String describe(List<LocalDate> days) {
        String first = DAY.format(days.getFirst());
        int more = days.size() - 1;
        return switch (more) {
            case 0 -> first;
            case 1 -> first + " and 1 more day";
            default -> first + " and " + more + " more days";
        };
    }
}
