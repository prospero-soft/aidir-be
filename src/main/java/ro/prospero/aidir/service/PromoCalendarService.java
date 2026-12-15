package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.PromoCalendarDTO;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.PromoSlotDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.service.PromoBookingService.Capacity;
import ro.prospero.aidir.service.PromoBookingService.SlotRun;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static ro.prospero.aidir.jooq.generated.Tables.CATEGORY;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_SLOT;

/**
 * The slots' calendars as the admin sees and changes them: how many positions each day has, and how much of
 * them is taken. A day's positions can be lowered, down to 0 to close it, but never below what is already
 * taken on it; the bookings that took it are the admin's to cancel first.
 */
@Service
public class PromoCalendarService {
    private final DSLContext dslContext;
    private final PromoBookingService bookings;

    public PromoCalendarService(DSLContext dslContext, PromoBookingService bookings) {
        this.dslContext = dslContext;
        this.bookings = bookings;
    }

    public List<PromoSlotDTO> slots() {
        return dslContext.selectFrom(PROMO_SLOT)
                         .orderBy(PROMO_SLOT.SUBJECT_KIND, PROMO_SLOT.CODE)
                         .fetch(row -> new PromoSlotDTO(row.getCode(), row.getLabel(), row.getPositions(),
                                                        row.getSharesPerPosition(), row.getScopeKind(), row.getSubjectKind()));
    }

    public PromoCalendarDTO days(String slotCode, String scope, LocalDate from, LocalDate to) {
        PromoSlot slot = slot(slotCode);
        List<String> violations = new ArrayList<>();
        String checkedScope = scope(slot, scope, violations);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= SlotSales.MAX_RANGE_DAYS) {
            violations.add("to: the range must run forwards, over at most " + SlotSales.MAX_RANGE_DAYS + " days");
        }
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Reading the calendar failed.", violations);
        }
        return calendar(dslContext, new SlotRun(slot, checkedScope, from, to));
    }

    /** Sets the day's positions under its lock, and answers the day as it now is. */
    public PromoCalendarDTO.Day setPositions(String slotCode, String scope, LocalDate day, int positions) {
        PromoSlot slot = slot(slotCode);
        List<String> violations = new ArrayList<>();
        String checkedScope = scope(slot, scope, violations);
        if (day.isBefore(LocalDate.now())) {
            violations.add("day: a day that has passed cannot be changed");
        }
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Changing the day failed.", violations);
        }

        return dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            SlotRun run = new SlotRun(slot, checkedScope, day, day);
            Capacity capacity = bookings.lockDays(tx, List.of(run)).get(run);
            int taken = taken(tx, run).get(day);
            if (positions * capacity.sharesPerPosition() < taken) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "%s is booked for %s on %s; cancel bookings before lowering it below that"
                                .formatted(slot.noun(), describe(taken, capacity.sharesPerPosition()), day));
            }
            bookings.setPositions(tx, slot, checkedScope, day, positions);
            return new PromoCalendarDTO.Day(day, positions, taken);
        });
    }

    private PromoCalendarDTO calendar(DSLContext ctx, SlotRun run) {
        Capacity capacity = bookings.capacity(ctx, run);
        Map<LocalDate, Integer> taken = taken(ctx, run);
        List<PromoCalendarDTO.Day> days = new ArrayList<>();
        taken.forEach((day, shares) -> days.add(new PromoCalendarDTO.Day(day, capacity.positionsOn(day), shares)));
        PromoBookingService.SlotSize size = bookings.sizes(ctx).get(run.slot());
        return new PromoCalendarDTO(run.slot().code(), run.scope(), size.positions(), size.sharesPerPosition(), days);
    }

    private Map<LocalDate, Integer> taken(DSLContext ctx, SlotRun run) {
        return PromoCapacity.occupancy(bookings.bookedDays(ctx, run, OffsetDateTime.now()), run.from(), run.to());
    }

    /** Positions when the slot is sold whole, shares of them when it is not. */
    private static String describe(int shares, int sharesPerPosition) {
        if (sharesPerPosition == 1) {
            return shares == 1 ? "1 position" : shares + " positions";
        }
        return "%d/%d of a position".formatted(shares, sharesPerPosition);
    }

    private static PromoSlot slot(String code) {
        try {
            return PromoSlot.fromCode(code);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No promo slot " + code);
        }
    }

    private String scope(PromoSlot slot, String scope, List<String> violations) {
        if (slot.scopeKind() == PromoSlot.ScopeKind.NONE) {
            if (scope != null && !scope.isEmpty()) {
                violations.add("scope: " + slot.code() + " is not split by category");
            }
            return "";
        }
        if (scope == null || scope.isBlank()) {
            violations.add("scope: choose a category");
            return null;
        }
        if (!dslContext.fetchExists(CATEGORY, CATEGORY.NAME.eq(scope))) {
            violations.add("scope: unknown category '" + scope + "'");
            return null;
        }
        return scope;
    }
}
