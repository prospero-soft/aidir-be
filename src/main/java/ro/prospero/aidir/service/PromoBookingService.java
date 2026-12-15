package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.PromoPlacement;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.jooq.generated.tables.records.PromoHoldRecord;
import ro.prospero.aidir.service.PromoCapacity.BookedDay;
import ro.prospero.aidir.service.PromoHoldRules.HoldWindow;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static ro.prospero.aidir.jooq.generated.Tables.PROMO_BOOKING;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_BOOKING_DAY;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_HOLD;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_SLOT;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_SLOT_DAY;

/**
 * The promo slot tables, for whatever a slot is sold to: deals, or tool promotions. Every method takes the
 * DSLContext to run on, so callers compose them inside their own transaction.
 *
 * <p>A hold is one open purchase form's claim; the bookings it reserves are its held bookings, and a booking
 * bought for a deal or a tool promotion is firm. Anything that adds a booking must hold the locks of the days
 * it covers, taken through {@link #lockDays}. Deleting needs no lock: it only ever frees room, so at worst a
 * writer counting at the same moment refuses a run that has just become free.
 */
@Component
public class PromoBookingService {
    /** The order {@link #lockDays} takes runs in, which with each run's days in order is the order of every lock. */
    private static final Comparator<SlotRun> LOCK_ORDER = Comparator.comparing(SlotRun::slot, PromoSlot.LOCK_ORDER)
                                                                    .thenComparing(SlotRun::scope)
                                                                    .thenComparing(SlotRun::from);

    /** A run of a slot's days in one scope, both ends inclusive. */
    public record SlotRun(PromoSlot slot, String scope, LocalDate from, LocalDate to) {
        int length() {
            return (int) ChronoUnit.DAYS.between(from, to) + 1;
        }
    }

    /** What a slot has when no day says otherwise: a day's capacity is {@code positions * sharesPerPosition}. */
    public record SlotSize(int positions, int sharesPerPosition) {
    }

    /** The shares each day of a run holds: its positions, times the slot's shares per position. */
    public record Capacity(int sharesPerPosition, Map<LocalDate, Integer> shares) {
        public int positionsOn(LocalDate day) {
            return shares.get(day) / sharesPerPosition;
        }
    }

    /**
     * A booking to insert: held when {@code holdId} is set, firm for {@code subjectId} when it is not. The
     * subject is a deal or a tool promotion, whichever the slot is sold to.
     */
    public record NewBooking(PromoSlot slot, String scope, long accountId, LocalDate start, LocalDate end,
                             int shares, UUID holdId, Long subjectId, PromoPlacement placement) {
    }

    /**
     * Creates the rows of the runs' days that have none yet, with the slot's positions, and locks them all,
     * in the slots' {@link PromoSlot#LOCK_ORDER}, then scope, then day. Every writer locks in that order, so
     * two that want some of the same days never wait on each other in a cycle; writers with no day in common
     * never wait at all.
     *
     * <p>Each run is created and locked by a single statement, which inserts its days in order and, for a day
     * that already has a row, takes the row's lock instead: an {@code ON CONFLICT DO UPDATE} locks the row it
     * conflicts with even when its {@code WHERE} leaves it unchanged. A separate insert and
     * {@code SELECT ... FOR UPDATE} would not do: a row a writer has just inserted stays locked by it until it
     * commits, so between the two statements it could hold a later day while it waits for an earlier one.
     */
    public Map<SlotRun, Capacity> lockDays(DSLContext tx, Collection<SlotRun> runs) {
        Map<SlotRun, Capacity> capacities = new LinkedHashMap<>();
        Map<PromoSlot, SlotSize> sizes = sizes(tx);
        runs.stream().distinct().sorted(LOCK_ORDER).forEach(run -> {
            Table<?> offsets = DSL.generateSeries(0, run.length() - 1).as("offsets", "n");
            Field<Integer> offset = DSL.field(DSL.name("offsets", "n"), Integer.class);
            tx.insertInto(PROMO_SLOT_DAY, PROMO_SLOT_DAY.SLOT, PROMO_SLOT_DAY.SCOPE, PROMO_SLOT_DAY.DAY,
                          PROMO_SLOT_DAY.POSITIONS)
              .select(DSL.select(PROMO_SLOT.CODE, DSL.val(run.scope()), plusDays(run.from(), offset),
                                 PROMO_SLOT.POSITIONS)
                         .from(PROMO_SLOT)
                         .crossJoin(offsets)
                         .where(PROMO_SLOT.CODE.eq(run.slot().code()))
                         .orderBy(offset))
              .onConflict(PROMO_SLOT_DAY.SLOT, PROMO_SLOT_DAY.SCOPE, PROMO_SLOT_DAY.DAY)
              .doUpdate()
              .set(PROMO_SLOT_DAY.POSITIONS, PROMO_SLOT_DAY.POSITIONS)
              .where(DSL.falseCondition())
              .execute();
            capacities.put(run, capacity(tx, run, sizes.get(run.slot())));
        });
        return capacities;
    }

    /** The capacity of each day of the run, read without locking, for what only displays it. */
    public Capacity capacity(DSLContext ctx, SlotRun run) {
        return capacity(ctx, run, sizes(ctx).get(run.slot()));
    }

    private Capacity capacity(DSLContext ctx, SlotRun run, SlotSize size) {
        Map<LocalDate, Integer> shares = new TreeMap<>();
        for (LocalDate day = run.from(); !day.isAfter(run.to()); day = day.plusDays(1)) {
            shares.put(day, size.positions() * size.sharesPerPosition());
        }
        ctx.select(PROMO_SLOT_DAY.DAY, PROMO_SLOT_DAY.POSITIONS)
           .from(PROMO_SLOT_DAY)
           .where(PROMO_SLOT_DAY.SLOT.eq(run.slot().code()))
           .and(PROMO_SLOT_DAY.SCOPE.eq(run.scope()))
           .and(PROMO_SLOT_DAY.DAY.between(run.from(), run.to()))
           .forEach(row -> shares.put(row.value1(), row.value2() * size.sharesPerPosition()));
        return new Capacity(size.sharesPerPosition(), shares);
    }

    /** Every slot's positions and shares per position, read without locking: neither changes under a booking. */
    public Map<PromoSlot, SlotSize> sizes(DSLContext ctx) {
        Map<PromoSlot, SlotSize> sizes = new EnumMap<>(PromoSlot.class);
        ctx.selectFrom(PROMO_SLOT)
           .forEach(row -> sizes.put(PromoSlot.fromCode(row.getCode()),
                                     new SlotSize(row.getPositions(), row.getSharesPerPosition())));
        return sizes;
    }

    /** Sets a day's positions. The caller has locked the day through {@link #lockDays}, which created its row. */
    public void setPositions(DSLContext tx, PromoSlot slot, String scope, LocalDate day, int positions) {
        tx.update(PROMO_SLOT_DAY)
          .set(PROMO_SLOT_DAY.POSITIONS, positions)
          .where(PROMO_SLOT_DAY.SLOT.eq(slot.code()))
          .and(PROMO_SLOT_DAY.SCOPE.eq(scope))
          .and(PROMO_SLOT_DAY.DAY.eq(day))
          .execute();
    }

    /**
     * Lapsed holds, with their held bookings. Nothing depends on it - a lapsed hold's days are not counted -
     * so it runs outside any lock, and skips the holds another request has locked rather than wait for them.
     */
    public void deleteLapsedHolds(DSLContext ctx, OffsetDateTime now) {
        ctx.deleteFrom(PROMO_HOLD)
           .where(PROMO_HOLD.ID.in(DSL.select(PROMO_HOLD.ID)
                                      .from(PROMO_HOLD)
                                      .where(PROMO_HOLD.EXPIRES_AT.le(now))
                                      .forUpdate()
                                      .skipLocked()))
           .execute();
    }

    /** The days of the run booked by bookings that are live at {@code now}: firm, or held by a hold that has not lapsed. */
    public List<BookedDay> bookedDays(DSLContext ctx, SlotRun run, OffsetDateTime now) {
        return ctx.select(PROMO_BOOKING_DAY.DAY, PROMO_BOOKING_DAY.ACCOUNT_ID, PROMO_BOOKING.SHARES,
                          PROMO_BOOKING.HOLD_ID)
                  .from(PROMO_BOOKING_DAY)
                  .join(PROMO_BOOKING).on(PROMO_BOOKING.ID.eq(PROMO_BOOKING_DAY.BOOKING_ID))
                  .leftJoin(PROMO_HOLD).on(PROMO_HOLD.ID.eq(PROMO_BOOKING.HOLD_ID))
                  .where(PROMO_BOOKING_DAY.SLOT.eq(run.slot().code()))
                  .and(PROMO_BOOKING_DAY.SCOPE.eq(run.scope()))
                  .and(PROMO_BOOKING_DAY.DAY.between(run.from(), run.to()))
                  .and(PROMO_BOOKING.HOLD_ID.isNull().or(PROMO_HOLD.EXPIRES_AT.gt(now)))
                  .fetch(row -> new BookedDay(row.value1(), row.value2(), row.value3(), row.value4() == null));
    }

    /**
     * The buyer's held bookings in the run's slot and scope that overlap it, other than {@code keptHold}'s:
     * the buyer can only have one of them, and the newest request is the one it means. Lapsed ones go too,
     * which clears the buyer's way past the one-position-per-day key.
     *
     * @param keptHold the hold asking, whose own held bookings are left; null deletes them all
     */
    public void deleteOtherHeldBookings(DSLContext tx, SlotRun run, long accountId, UUID keptHold) {
        tx.deleteFrom(PROMO_BOOKING)
          .where(PROMO_BOOKING.SLOT.eq(run.slot().code()))
          .and(PROMO_BOOKING.SCOPE.eq(run.scope()))
          .and(PROMO_BOOKING.ACCOUNT_ID.eq(accountId))
          .and(PROMO_BOOKING.HOLD_ID.isNotNull())
          .and(keptHold == null ? DSL.noCondition() : PROMO_BOOKING.HOLD_ID.ne(keptHold))
          .and(PROMO_BOOKING.START_DATE.le(run.to()))
          .and(PROMO_BOOKING.END_DATE.ge(run.from()))
          .execute();
    }

    /** Inserts the booking and a row for each of its days, whose locks the caller holds. */
    public void insert(DSLContext tx, NewBooking booking) {
        SubjectKind kind = booking.slot().subjectKind();
        long id = tx.insertInto(PROMO_BOOKING)
                    .set(PROMO_BOOKING.SLOT, booking.slot().code())
                    .set(PROMO_BOOKING.SCOPE, booking.scope())
                    .set(PROMO_BOOKING.ACCOUNT_ID, booking.accountId())
                    .set(PROMO_BOOKING.START_DATE, booking.start())
                    .set(PROMO_BOOKING.END_DATE, booking.end())
                    .set(PROMO_BOOKING.SHARES, booking.shares())
                    .set(PROMO_BOOKING.HOLD_ID, booking.holdId())
                    .set(subjectId(kind), booking.subjectId())
                    .set(placement(kind), booking.placement().wire())
                    .returningResult(PROMO_BOOKING.ID)
                    .fetchOne(PROMO_BOOKING.ID);
        insertBookedDays(tx, id, new SlotRun(booking.slot(), booking.scope(), booking.start(), booking.end()),
                         booking.accountId());
    }

    private static void insertBookedDays(DSLContext tx, long bookingId, SlotRun run, long accountId) {
        Table<?> offsets = DSL.generateSeries(0, run.length() - 1).as("offsets", "n");
        Field<Integer> offset = DSL.field(DSL.name("offsets", "n"), Integer.class);
        tx.insertInto(PROMO_BOOKING_DAY, PROMO_BOOKING_DAY.BOOKING_ID, PROMO_BOOKING_DAY.SLOT,
                      PROMO_BOOKING_DAY.SCOPE, PROMO_BOOKING_DAY.ACCOUNT_ID, PROMO_BOOKING_DAY.DAY)
          .select(DSL.select(DSL.val(bookingId), DSL.val(run.slot().code()), DSL.val(run.scope()),
                             DSL.val(accountId), plusDays(run.from(), offset))
                     .from(offsets))
          .execute();
    }

    private static Field<LocalDate> plusDays(LocalDate day, Field<Integer> days) {
        return DSL.field("{0} + {1}", SQLDataType.LOCALDATE, DSL.val(day), days);
    }

    /**
     * Opens the hold, or renews it, and answers its new window. Empty when the id is another account's: the
     * id comes from the client, and a guessed one must not reach anyone else's hold.
     *
     * <p>Only {@link SlotSales} renews a hold, in the transaction that then rewrites the hold's held bookings
     * under their days' locks. A hold that had lapsed is counted again from that rewrite, never from the
     * renewal alone; keep it that way, or a lapsed hold's days would come back without being checked.
     */
    public Optional<HoldWindow> openOrRenewHold(DSLContext tx, long accountId, UUID holdId, OffsetDateTime now,
                                                Duration holdTtl, Duration maxHoldLife) {
        HoldWindow fresh = PromoHoldRules.next(null, now, holdTtl, maxHoldLife);
        int inserted = tx.insertInto(PROMO_HOLD)
                         .set(PROMO_HOLD.ID, holdId)
                         .set(PROMO_HOLD.ACCOUNT_ID, accountId)
                         .set(PROMO_HOLD.STARTED_AT, fresh.startedAt())
                         .set(PROMO_HOLD.EXPIRES_AT, fresh.expiresAt())
                         .onConflict(PROMO_HOLD.ID)
                         .doNothing()
                         .execute();
        if (inserted == 1) {
            return Optional.of(fresh);
        }

        PromoHoldRecord stored = tx.selectFrom(PROMO_HOLD).where(PROMO_HOLD.ID.eq(holdId)).forUpdate().fetchOne();
        if (stored == null || stored.getAccountId() != accountId) {
            return Optional.empty();
        }
        HoldWindow renewed = PromoHoldRules.next(new HoldWindow(stored.getStartedAt(), stored.getExpiresAt()),
                                                 now, holdTtl, maxHoldLife);
        stored.setStartedAt(renewed.startedAt());
        stored.setExpiresAt(renewed.expiresAt());
        stored.store();
        return Optional.of(renewed);
    }

    /**
     * Deletes the hold, and with it everything it held. Deleting a hold that is gone, or not the buyer's, is a
     * no-op.
     */
    public void deleteHold(DSLContext tx, long accountId, UUID holdId) {
        tx.deleteFrom(PROMO_HOLD).where(PROMO_HOLD.ID.eq(holdId)).and(PROMO_HOLD.ACCOUNT_ID.eq(accountId)).execute();
    }

    /** Deletes the hold's held bookings and keeps the hold, for a request that replaces everything it holds. */
    public void deleteHeldBookings(DSLContext tx, UUID holdId) {
        tx.deleteFrom(PROMO_BOOKING).where(PROMO_BOOKING.HOLD_ID.eq(holdId)).execute();
    }

    /** Deletes the firm bookings of a deal or tool promotion. */
    public void deleteBookingsOf(DSLContext tx, SubjectKind kind, long subjectId) {
        tx.deleteFrom(PROMO_BOOKING).where(subjectId(kind).eq(subjectId)).execute();
    }

    /**
     * Frees the subject's positions from {@code day} on: the runs that have not started go, and the ones under
     * way end the day before. What has already run stays booked.
     */
    public void endFrom(DSLContext tx, SubjectKind kind, long subjectId, LocalDate day) {
        tx.deleteFrom(PROMO_BOOKING)
          .where(subjectId(kind).eq(subjectId))
          .and(PROMO_BOOKING.START_DATE.ge(day))
          .execute();
        tx.deleteFrom(PROMO_BOOKING_DAY)
          .where(PROMO_BOOKING_DAY.BOOKING_ID.in(DSL.select(PROMO_BOOKING.ID)
                                                    .from(PROMO_BOOKING)
                                                    .where(subjectId(kind).eq(subjectId))))
          .and(PROMO_BOOKING_DAY.DAY.ge(day))
          .execute();
        tx.update(PROMO_BOOKING)
          .set(PROMO_BOOKING.END_DATE, day.minusDays(1))
          .where(subjectId(kind).eq(subjectId))
          .and(PROMO_BOOKING.END_DATE.ge(day))
          .execute();
    }

    /** A firm booking of a subject, with where and when it runs. */
    public record SubjectBooking(long id, PromoSlot slot, String scope, long accountId, LocalDate start,
                                 LocalDate end, int shares) {
    }

    public List<SubjectBooking> forSubject(DSLContext ctx, SubjectKind kind, long subjectId) {
        return ctx.select(PROMO_BOOKING.ID, PROMO_BOOKING.SLOT, PROMO_BOOKING.SCOPE, PROMO_BOOKING.ACCOUNT_ID,
                          PROMO_BOOKING.START_DATE, PROMO_BOOKING.END_DATE, PROMO_BOOKING.SHARES)
                  .from(PROMO_BOOKING)
                  .where(subjectId(kind).eq(subjectId))
                  .fetch(row -> new SubjectBooking(row.value1(), PromoSlot.fromCode(row.value2()), row.value3(),
                                                   row.value4(), row.value5(), row.value6(), row.value7()));
    }

    /** Deletes a booking's days, leaving the booking, for one about to be moved. */
    public void deleteBookedDays(DSLContext tx, long bookingId) {
        tx.deleteFrom(PROMO_BOOKING_DAY).where(PROMO_BOOKING_DAY.BOOKING_ID.eq(bookingId)).execute();
    }

    /** Gives a booking whose days were deleted a new run. For development only, with the new days locked. */
    public void move(DSLContext tx, SubjectBooking booking, LocalDate start, LocalDate end) {
        tx.update(PROMO_BOOKING)
          .set(PROMO_BOOKING.START_DATE, start)
          .set(PROMO_BOOKING.END_DATE, end)
          .where(PROMO_BOOKING.ID.eq(booking.id()))
          .execute();
        insertBookedDays(tx, booking.id(), new SlotRun(booking.slot(), booking.scope(), start, end),
                         booking.accountId());
    }

    /** The column a booking names its deal or tool promotion in. */
    private static Field<Long> subjectId(SubjectKind kind) {
        return switch (kind) {
            case DEAL -> PROMO_BOOKING.DEAL_ID;
            case TOOL -> PROMO_BOOKING.TOOL_PROMOTION_ID;
        };
    }

    private static Field<String> placement(SubjectKind kind) {
        return switch (kind) {
            case DEAL -> PROMO_BOOKING.PLACEMENT;
            case TOOL -> PROMO_BOOKING.TOOL_PLACEMENT;
        };
    }
}
