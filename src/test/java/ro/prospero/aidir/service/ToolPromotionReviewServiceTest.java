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
import ro.prospero.aidir.jooq.generated.tables.records.ToolPromotionRecord;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION;

class ToolPromotionReviewServiceTest {
    private static final DSLContext CREATE = DSL.using(SQLDialect.POSTGRES);

    private static ToolPromotionReviewService service(String status, PromoBookingService promoBookings) {
        MockDataProvider database = context -> {
            if (context.sql().toLowerCase().contains("for update")) {
                ToolPromotionRecord promotion = CREATE.newRecord(TOOL_PROMOTION);
                promotion.setId(7L);
                promotion.setAccountId(1L);
                promotion.setToolId(3L);
                promotion.setStatus(status);
                Result<ToolPromotionRecord> promotions = CREATE.newResult(TOOL_PROMOTION);
                promotions.add(promotion);
                return new MockResult[]{new MockResult(1, promotions)};
            }
            return new MockResult[]{new MockResult(1)};
        };
        return new ToolPromotionReviewService(DSL.using(new MockConnection(database), SQLDialect.POSTGRES),
                                              mock(ToolPromotionRows.class), mock(ToolPromotionService.class),
                                              mock(ToolCards.class), mock(DevVendorAccounts.class),
                                              mock(VendorContacts.class), promoBookings,
                                              mock(ToolSlotHoldService.class));
    }

    @Test
    void aRejectedPromotionGivesUpTheDatesItBooked() {
        PromoBookingService promoBookings = mock(PromoBookingService.class);

        service("pending", promoBookings).reject(7L, "The headline is misleading.");

        verify(promoBookings).deleteBookingsOf(any(), eq(SubjectKind.TOOL), eq(7L));
    }

    @Test
    void anApprovedPromotionKeepsThem() {
        PromoBookingService promoBookings = mock(PromoBookingService.class);

        service("pending", promoBookings).approve(7L);

        verify(promoBookings, never()).deleteBookingsOf(any(), any(), eq(7L));
    }
}
