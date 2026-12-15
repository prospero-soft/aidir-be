package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.Result;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockDataProvider;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.DealDTO;
import ro.prospero.aidir.data.DealPayload.Info;
import ro.prospero.aidir.data.DealPayload.Offer;
import ro.prospero.aidir.data.DealPayload.PlacementContent;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.OfferType;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.exception.SlotUnavailableException;
import ro.prospero.aidir.jooq.generated.tables.records.DealRecord;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL;

class DealServiceSubmitTest {
    private static final DSLContext CREATE = DSL.using(SQLDialect.POSTGRES);

    /** The draft the lock finds, and whether the vendor has a published tool; every statement is kept. */
    private static MockDataProvider database(boolean publishedTool, List<String> statements) {
        return context -> {
            String sql = context.sql().toLowerCase();
            statements.add(sql);
            if (sql.contains("for update")) {
                DealRecord draft = CREATE.newRecord(DEAL);
                draft.setId(7L);
                draft.setAccountId(1L);
                draft.setStatus("draft");
                Result<DealRecord> deals = CREATE.newResult(DEAL);
                deals.add(draft);
                return new MockResult[]{new MockResult(1, deals)};
            }
            if (sql.contains("exists")) {
                Field<Boolean> exists = DSL.field("exists", Boolean.class);
                Record1<Boolean> answer = CREATE.newRecord(exists).values(publishedTool);
                Result<Record1<Boolean>> result = CREATE.newResult(exists);
                result.add(answer);
                return new MockResult[]{new MockResult(1, result)};
            }
            return new MockResult[]{new MockResult(1)};
        };
    }

    /** A deal the submission rules pass, in the banner from today. */
    private static DealDTO completeDeal() {
        Offer offer = new Offer(OfferType.PERCENTAGE, "EUR", new BigDecimal("100"), new BigDecimal("60"), 40, 12, null,
                                null, null, null, null, null, null, "Get Started", "https://acme.example", null,
                                "30% OFF");
        PlacementContent banner = new PlacementContent(new Schedule(7, LocalDate.now(), null),
                                                       new Info("Flash Sale", "Everything at 40% off"), offer);
        return new DealDTO(7L, DealStatus.DRAFT, List.of(Placement.BANNER), false, null, null, null, "Acme Writer",
                           "Writing & Content Creation", null, "Write faster", "/media/deals/7/logo.png",
                           "Writes everything faster.", Map.of(Placement.BANNER.wire(), banner), null,
                           OffsetDateTime.now(), OffsetDateTime.now(), null, null);
    }

    private static boolean updatedTheDeal(List<String> statements) {
        return statements.stream().anyMatch(sql -> sql.startsWith("update") && sql.contains("\"deal\""));
    }

    @Test
    void aVendorWithoutAPublishedToolCannotSubmit() {
        DealRows dealRows = mock(DealRows.class);
        DealSlotHoldService dealSlotHolds = mock(DealSlotHoldService.class);
        DealService service = new DealService(DSL.using(new MockConnection(database(false, new CopyOnWriteArrayList<>())),
                                                        SQLDialect.POSTGRES),
                                              dealRows, mock(FileStorageService.class), dealSlotHolds);

        ResponseStatusException refused = catchThrowableOfType(ResponseStatusException.class,
                                                                () -> service.submit(1L, 7L, null));

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(refused.getReason()).contains("approved and listed");
        verifyNoInteractions(dealRows, dealSlotHolds);
    }

    @Test
    void aDealWhoseDatesAreTakenStaysADraft() {
        List<String> statements = new CopyOnWriteArrayList<>();
        DealRows dealRows = mock(DealRows.class);
        when(dealRows.readOne(any(), any())).thenReturn(Optional.of(new DealRows.StoredDeal(1L, completeDeal())));
        DealSlotHoldService dealSlotHolds = mock(DealSlotHoldService.class);
        when(dealSlotHolds.bookForSubmit(any(), anyLong(), any(), any()))
                .thenReturn(List.of("banner.startDate: There's no room left in the top banner on 12 Oct 2026"));
        DealService service = new DealService(DSL.using(new MockConnection(database(true, statements)),
                                                        SQLDialect.POSTGRES),
                                              dealRows, mock(FileStorageService.class), dealSlotHolds);
        UUID hold = UUID.randomUUID();

        SlotUnavailableException refused = catchThrowableOfType(SlotUnavailableException.class,
                                                                () -> service.submit(1L, 7L, hold));

        assertThat(refused.getConstraintViolations()).containsExactly(
                "banner.startDate: There's no room left in the top banner on 12 Oct 2026");
        assertThat(updatedTheDeal(statements)).isFalse();
        verify(dealSlotHolds, never()).deleteHold(anyLong(), any());
    }

    @Test
    void aDealThatFitsIsBookedThenSentToReviewAndTheFormsHoldIsLetGo() {
        List<String> statements = new CopyOnWriteArrayList<>();
        DealRows dealRows = mock(DealRows.class);
        when(dealRows.readOne(any(), any())).thenReturn(Optional.of(new DealRows.StoredDeal(1L, completeDeal())));
        DealSlotHoldService dealSlotHolds = mock(DealSlotHoldService.class);
        when(dealSlotHolds.bookForSubmit(any(), anyLong(), any(), any())).thenReturn(List.of());
        DealService service = new DealService(DSL.using(new MockConnection(database(true, statements)),
                                                        SQLDialect.POSTGRES),
                                              dealRows, mock(FileStorageService.class), dealSlotHolds);
        UUID hold = UUID.randomUUID();

        service.submit(1L, 7L, hold);

        verify(dealSlotHolds).bookForSubmit(any(), eq(1L), any(), any());
        assertThat(updatedTheDeal(statements)).isTrue();
        verify(dealSlotHolds).deleteHold(1L, hold);
    }
}
