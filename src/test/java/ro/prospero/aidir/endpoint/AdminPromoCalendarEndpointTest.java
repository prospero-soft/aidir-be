package ro.prospero.aidir.endpoint;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import ro.prospero.aidir.data.PromoCalendarDTO;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The promo calendar is the admin's: a vendor cannot close a day, and a day's positions are validated. */
class AdminPromoCalendarEndpointTest extends EndpointSecurityTestBase {
    private static final LocalDate DAY = LocalDate.now().plusDays(30);
    private static final String DAY_PATH = "/api/admin/promo-calendar/tool-spotlight/days/" + DAY;

    @Test
    void theAdminSetsADaysPositions() throws Exception {
        when(promoCalendarService.setPositions("tool-spotlight", null, DAY, 0))
                .thenReturn(new PromoCalendarDTO.Day(DAY, 0, 0));

        mockMvc.perform(putWithCsrf(DAY_PATH).contentType(MediaType.APPLICATION_JSON)
                                             .content("{\"positions\":0}")
                                             .cookie(signIn(ADMIN)))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.positions").value(0));

        verify(promoCalendarService).setPositions("tool-spotlight", null, DAY, 0);
    }

    @Test
    void aVendorCannotChangeTheCalendar() throws Exception {
        mockMvc.perform(putWithCsrf(DAY_PATH).contentType(MediaType.APPLICATION_JSON)
                                             .content("{\"positions\":0}")
                                             .cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());

        verifyNoInteractions(promoCalendarService);
    }

    @Test
    void negativePositionsAreRefusedBeforeTheServiceIsAsked() throws Exception {
        mockMvc.perform(putWithCsrf(DAY_PATH).contentType(MediaType.APPLICATION_JSON)
                                             .content("{\"positions\":-1}")
                                             .cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verify(promoCalendarService, never()).setPositions(anyString(), any(), any(), anyInt());
    }
}
