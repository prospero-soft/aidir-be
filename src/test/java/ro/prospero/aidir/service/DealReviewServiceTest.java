package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.Result;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockDataProvider;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.jooq.generated.tables.records.DealRecord;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL;

class DealReviewServiceTest {
    private static final DSLContext CREATE = DSL.using(SQLDialect.POSTGRES);

    private static DealReviewService service(String status, PromoBookingService promoBookings) {
        MockDataProvider database = context -> {
            if (context.sql().toLowerCase().contains("for update")) {
                DealRecord deal = CREATE.newRecord(DEAL);
                deal.setId(7L);
                deal.setAccountId(1L);
                deal.setStatus(status);
                Result<DealRecord> deals = CREATE.newResult(DEAL);
                deals.add(deal);
                return new MockResult[]{new MockResult(1, deals)};
            }
            return new MockResult[]{new MockResult(1)};
        };
        return new DealReviewService(DSL.using(new MockConnection(database), SQLDialect.POSTGRES),
                                     mock(DealRows.class), mock(DealService.class), mock(DevVendorAccounts.class),
                                     mock(VendorContacts.class), promoBookings, mock(DealSlotHoldService.class),
                                     mock(FileStorageService.class));
    }

    @Test
    void aRejectedDealGivesUpTheDatesItBooked() {
        PromoBookingService promoBookings = mock(PromoBookingService.class);

        service("pending", promoBookings).reject(7L, "The offer is not a discount.");

        verify(promoBookings).deleteBookingsOf(any(), eq(SubjectKind.DEAL), eq(7L));
    }

    @Test
    void anApprovedDealKeepsThem() {
        PromoBookingService promoBookings = mock(PromoBookingService.class);

        service("pending", promoBookings).approve(7L);

        verify(promoBookings, never()).deleteBookingsOf(any(), eq(SubjectKind.DEAL), eq(7L));
    }
}
