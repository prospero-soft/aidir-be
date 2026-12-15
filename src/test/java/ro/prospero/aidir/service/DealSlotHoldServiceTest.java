package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.Record4;
import org.jooq.Result;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockDataProvider;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.SlotHoldRequest;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.jooq.generated.tables.records.PromoHoldRecord;
import ro.prospero.aidir.jooq.generated.tables.records.PromoSlotRecord;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_BOOKING;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_BOOKING_DAY;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_HOLD;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_SLOT;
import static ro.prospero.aidir.jooq.generated.Tables.PROMO_SLOT_DAY;

/**
 * The order the hold request reads and writes in, against a database that answers from the test. Whether
 * the SQL does what it says is left to a database; this is about which statements run, and when.
 */
class DealSlotHoldServiceTest {
    private static final DSLContext CREATE = DSL.using(SQLDialect.POSTGRES);
    private static final long VENDOR = 1L;
    private static final UUID HOLD = UUID.fromString("6f1c2d64-6a51-4c39-9a6e-2b1f00c4d7aa");
    private static final LocalDate START = LocalDate.now().plusDays(10);

    /** What a test's database holds: every slot's positions, the stored hold's owner, the live bookings. */
    private record Answers(int positions, Long storedHoldOwner, Function<String, List<Long>> otherBuyersIn) {
    }

    private final List<String> statements = new CopyOnWriteArrayList<>();
    private final List<String> lockedSlots = new CopyOnWriteArrayList<>();

    private DealSlotHoldService service(Answers answers) {
        MockDataProvider database = context -> {
            String sql = context.sql().toLowerCase();
            statements.add(sql);
            if (is(sql, "insert", "promo_slot_day")) {
                lockedSlots.add(slotCodeIn(context.bindings()));
                return new MockResult[]{new MockResult(7)};
            }
            if (is(sql, "select", "promo_slot_day")) {
                return new MockResult[]{new MockResult(0, CREATE.newResult(PROMO_SLOT_DAY.DAY,
                                                                           PROMO_SLOT_DAY.POSITIONS))};
            }
            if (is(sql, "select", "promo_slot")) {
                Result<PromoSlotRecord> rows = CREATE.newResult(PROMO_SLOT);
                for (PromoSlot code : PromoSlot.values()) {
                    PromoSlotRecord slot = CREATE.newRecord(PROMO_SLOT);
                    slot.setCode(code.code());
                    slot.setPositions(answers.positions());
                    slot.setSharesPerPosition(1);
                    rows.add(slot);
                }
                return new MockResult[]{new MockResult(rows.size(), rows)};
            }
            if (is(sql, "insert", "promo_booking")) {
                Result<Record1<Long>> id = CREATE.newResult(PROMO_BOOKING.ID);
                id.add(CREATE.newRecord(PROMO_BOOKING.ID).values(500L + statements.size()));
                return new MockResult[]{new MockResult(1, id)};
            }
            if (is(sql, "insert", "promo_hold")) {
                return new MockResult[]{new MockResult(answers.storedHoldOwner() == null ? 1 : 0)};
            }
            if (sql.contains("\"promo_hold\"") && sql.contains("for update")) {
                PromoHoldRecord stored = CREATE.newRecord(PROMO_HOLD);
                stored.setId(HOLD);
                stored.setAccountId(answers.storedHoldOwner());
                stored.setStartedAt(OffsetDateTime.now().minusMinutes(5));
                stored.setExpiresAt(OffsetDateTime.now().plusMinutes(15));
                Result<PromoHoldRecord> rows = CREATE.newResult(PROMO_HOLD);
                rows.add(stored);
                return new MockResult[]{new MockResult(1, rows)};
            }
            if (sql.contains("exists")) {
                Field<Boolean> exists = DSL.field("exists", Boolean.class);
                Record1<Boolean> answer = CREATE.newRecord(exists).values(true);
                Result<Record1<Boolean>> result = CREATE.newResult(exists);
                result.add(answer);
                return new MockResult[]{new MockResult(1, result)};
            }
            if (is(sql, "select", "promo_booking_day")) {
                Result<Record4<LocalDate, Long, Integer, UUID>> rows =
                        CREATE.newResult(PROMO_BOOKING_DAY.DAY, PROMO_BOOKING_DAY.ACCOUNT_ID, PROMO_BOOKING.SHARES,
                                         PROMO_BOOKING.HOLD_ID);
                for (Long buyer : answers.otherBuyersIn().apply(slotCodeIn(context.bindings()))) {
                    for (int day = 0; day < 7; day++) {
                        rows.add(CREATE.newRecord(PROMO_BOOKING_DAY.DAY, PROMO_BOOKING_DAY.ACCOUNT_ID,
                                                  PROMO_BOOKING.SHARES, PROMO_BOOKING.HOLD_ID)
                                       .values(START.plusDays(day), buyer, 1, null));
                    }
                }
                return new MockResult[]{new MockResult(rows.size(), rows)};
            }
            return new MockResult[]{new MockResult(1)};
        };
        return new DealSlotHoldService(DSL.using(new MockConnection(database), SQLDialect.POSTGRES),
                                       new PromoBookingService(), Duration.ofMinutes(20), Duration.ofMinutes(60));
    }

    /** The slot a statement is about, whichever of its bindings names it. */
    private static String slotCodeIn(Object[] bindings) {
        for (Object binding : bindings) {
            for (PromoSlot slot : PromoSlot.values()) {
                if (slot.code().equals(binding)) {
                    return slot.code();
                }
            }
        }
        throw new AssertionError("No slot among " + List.of(bindings));
    }

    private static SlotHoldRequest.Item<Placement> item(Placement placement) {
        return new SlotHoldRequest.Item<>(placement, START, 7, null);
    }

    private List<String> bookingInserts() {
        return statements.stream().filter(sql -> is(sql, "insert", "promo_booking")).toList();
    }

    private List<String> bookingDayInserts() {
        return statements.stream().filter(sql -> is(sql, "insert", "promo_booking_day")).toList();
    }

    @Test
    void theSlotsAreLockedInOneOrderWhateverOrderTheyAreAskedFor() {
        DealSlotHoldService service = service(new Answers(3, null, slot -> List.of()));

        SlotHoldDTO<Placement> hold = service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(
                "Coding", List.of(item(Placement.BANNER), item(Placement.TOP_CATEGORY), item(Placement.SPOTLIGHTS))));

        assertThat(lockedSlots).containsExactly("deals-spotlight", "deals-top-category", "promo-bar");
        assertThat(hold.items()).extracting(SlotHoldDTO.ItemStatus::status).containsOnly(SlotHoldDTO.Status.HELD);
        assertThat(hold.expiresInSeconds()).isEqualTo(Duration.ofMinutes(20).toSeconds());
        assertThat(bookingInserts()).hasSize(3);
        assertThat(bookingDayInserts()).hasSize(3);
    }

    @Test
    void lapsedHoldsAreClearedBeforeTheDaysAreLockedAndTheFormsOldPicksDroppedBeforeAnythingIsBooked() {
        DealSlotHoldService service = service(new Answers(1, null, slot -> List.of()));

        service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(null, List.of(item(Placement.BANNER))));

        int purge = indexOf(sql -> is(sql, "delete", "promo_hold"));
        int lock = indexOf(sql -> is(sql, "insert", "promo_slot_day"));
        int clear = indexOf(sql -> is(sql, "delete", "promo_booking"));
        int insert = indexOf(sql -> is(sql, "insert", "promo_booking"));
        assertThat(purge).isLessThan(lock);
        assertThat(lock).isLessThan(clear);
        assertThat(clear).isLessThan(insert);
        assertThat(statements.get(lock)).contains("on conflict").contains("order by");
    }

    @Test
    void aShareLargerThanAPositionIsRefusedBeforeAnythingIsLocked() {
        DealSlotHoldService service = service(new Answers(1, null, slot -> List.of()));

        ApiPayloadValidationException refused = catchThrowableOfType(ApiPayloadValidationException.class,
                () -> service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(
                        null, List.of(new SlotHoldRequest.Item<>(Placement.BANNER, START, 7, 2)))));

        assertThat(refused.getConstraintViolations())
                .containsExactly("banner.shares: this placement is only sold as a whole position");
        assertThat(lockedSlots).isEmpty();
    }

    @Test
    void aFullSlotIsReportedWithoutCostingTheOthersTheirHold() {
        DealSlotHoldService service = service(
                new Answers(1, null, slot -> slot.equals("promo-bar") ? List.of(2L) : List.of()));

        SlotHoldDTO<Placement> hold = service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(
                null, List.of(item(Placement.BANNER), item(Placement.HOMEPAGE))));

        assertThat(hold.items()).extracting(SlotHoldDTO.ItemStatus::placement, SlotHoldDTO.ItemStatus::status)
                                .containsExactly(tuple(Placement.BANNER, SlotHoldDTO.Status.FULL),
                                                 tuple(Placement.HOMEPAGE, SlotHoldDTO.Status.HELD));
        assertThat(hold.items().getFirst().days()).hasSize(7);
        assertThat(bookingInserts()).hasSize(1);
        assertThat(hold.expiresAt()).isNotNull();
    }

    @Test
    void whenNothingCouldBeHeldTheHoldIsLetGo() {
        DealSlotHoldService service = service(new Answers(1, null, slot -> List.of(2L)));

        SlotHoldDTO<Placement> hold = service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(null, List.of(item(Placement.BANNER))));

        assertThat(hold.expiresAt()).isNull();
        assertThat(bookingInserts()).isEmpty();
        assertThat(is(statements.getLast(), "delete", "promo_hold")).isTrue();
    }

    @Test
    void anotherAccountsHoldIsA404() {
        DealSlotHoldService service = service(new Answers(1, 99L, slot -> List.of()));

        ResponseStatusException refused = catchThrowableOfType(ResponseStatusException.class,
                () -> service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(null, List.of(item(Placement.BANNER)))));

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(bookingInserts()).isEmpty();
    }

    @Test
    void anEmptyRequestOnlyReleasesTheHold() {
        DealSlotHoldService service = service(new Answers(1, null, slot -> List.of()));

        SlotHoldDTO<Placement> hold = service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(null, List.of()));

        assertThat(hold.items()).isEmpty();
        assertThat(lockedSlots).isEmpty();
        assertThat(statements).singleElement().satisfies(sql -> assertThat(sql).startsWith("delete from"));
    }

    @Test
    void theTopOfACategoryNeedsTheCategoryAndThePlacementsWithNoLimitCannotBeHeld() {
        DealSlotHoldService service = service(new Answers(1, null, slot -> List.of()));

        ApiPayloadValidationException refused = catchThrowableOfType(ApiPayloadValidationException.class,
                () -> service.holdOnly(VENDOR, HOLD, new SlotHoldRequest<>(
                        null, List.of(item(Placement.TOP_CATEGORY), item(Placement.SIDEBAR)))));

        assertThat(refused.getConstraintViolations()).containsExactly(
                "top-category.category: Choose a category first",
                "sidebar.placement: this placement has no limit, so there is nothing to hold");
        assertThat(statements).isEmpty();
    }

    /** A statement of that kind on that table, however jOOQ qualifies the name. */
    private static boolean is(String sql, String verb, String table) {
        return sql.startsWith(verb) && sql.contains("\"" + table + "\"");
    }

    private int indexOf(Predicate<String> statement) {
        List<String> seen = new ArrayList<>(statements);
        for (int i = 0; i < seen.size(); i++) {
            if (statement.test(seen.get(i))) {
                return i;
            }
        }
        throw new AssertionError("No such statement in " + seen);
    }
}
