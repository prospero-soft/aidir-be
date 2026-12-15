package ro.prospero.aidir.endpoint;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.SlotAvailabilityDTO;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.SlotHoldRequest;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The deal form's slot routes as the web layer sees them: who may call them, how a hold request reaches the
 * service, and what a bad one answers. What the service does with it is tested on the service.
 */
class VendorDealSlotEndpointTest extends EndpointSecurityTestBase {
    private static final long VENDOR_ID = 1L;
    private static final UUID HOLD = UUID.fromString("6f1c2d64-6a51-4c39-9a6e-2b1f00c4d7aa");
    private static final LocalDate START = LocalDate.now().plusDays(20);
    private static final String HOLDS = "/api/vendor/deal-slots/holds/" + HOLD;

    private static String holdBody(LocalDate start, int days) {
        return """
               {"category":"Coding","items":[{"placement":"banner","startDate":"%s","durationDays":%d}]}
               """.formatted(start, days);
    }

    @Test
    void holdingWithoutASessionIsA401() throws Exception {
        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON).content(holdBody(START, 7)))
               .andExpect(status().isUnauthorized());

        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void aTalentAccountIsA403() throws Exception {
        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                          .content(holdBody(START, 7))
                                          .cookie(signIn(TALENT)))
               .andExpect(status().isForbidden());

        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void holdingWithoutTheCsrfHeaderIsA403() throws Exception {
        mockMvc.perform(put(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                  .content(holdBody(START, 7))
                                  .cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());

        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void aHoldRequestReachesTheServiceForTheSessionsVendor() throws Exception {
        OffsetDateTime expires = OffsetDateTime.parse("2026-10-12T10:20:00Z");
        when(dealSlotHoldService.holdOnly(anyLong(), any(), any())).thenReturn(new SlotHoldDTO<>(
                expires, 1200L, false,
                List.of(new SlotHoldDTO.ItemStatus<>(Placement.BANNER, SlotHoldDTO.Status.HELD, List.of()))));

        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                          .content(holdBody(START, 7))
                                          .cookie(signIn(VENDOR)))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.expiresInSeconds").value(1200))
               .andExpect(jsonPath("$.capped").value(false))
               .andExpect(jsonPath("$.items[0].placement").value("banner"))
               .andExpect(jsonPath("$.items[0].status").value("held"));

        verify(dealSlotHoldService).holdOnly(
                eq(VENDOR_ID), eq(HOLD),
                argThat((SlotHoldRequest<Placement> request) -> request.category().equals("Coding")
                                                     && request.items().getFirst().startDate().equals(START)
                                                     && request.items().getFirst().durationDays() == 7));
    }

    @Test
    void aStartDateInThePastIsA400() throws Exception {
        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                          .content(holdBody(LocalDate.now().minusDays(1), 7))
                                          .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest())
               .andExpect(jsonPath("$.constraintViolations[0]").value(
                       "items[0].startDate: The start date can't be in the past"));

        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void aDurationOutOfRangeIsA400() throws Exception {
        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                          .content(holdBody(START, 0))
                                          .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest())
               .andExpect(jsonPath("$.constraintViolations[0]").value(startsWith("items[0].durationDays: ")));

        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void aHoldIdThatIsNotAUuidIsA400() throws Exception {
        mockMvc.perform(putWithCsrf("/api/vendor/deal-slots/holds/not-a-uuid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(holdBody(START, 7))
                                .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest());

        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void releasingAnswersWithNoContent() throws Exception {
        mockMvc.perform(delete(HOLDS).cookie(new Cookie(CSRF_COOKIE, CSRF_TOKEN))
                                     .header(CSRF_HEADER, CSRF_TOKEN)
                                     .cookie(signIn(VENDOR)))
               .andExpect(status().isNoContent());

        verify(dealSlotHoldService).deleteHold(VENDOR_ID, HOLD);
    }

    @Test
    void availabilityIsReadForTheSessionsVendor() throws Exception {
        LocalDate from = LocalDate.of(2027, 1, 1);
        when(dealSlotHoldService.availability(anyLong(), any(), any(), any(), any())).thenReturn(
                new SlotAvailabilityDTO<>(Placement.HOMEPAGE, 4, 1,
                                          List.of(new SlotAvailabilityDTO.Day(from, 4, 1, false))));

        mockMvc.perform(get("/api/vendor/deal-slots/availability")
                                .param("placement", "homepage")
                                .param("from", "2027-01-01")
                                .param("to", "2027-03-31")
                                .cookie(signIn(VENDOR)))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.positions").value(4))
               .andExpect(jsonPath("$.sharesPerPosition").value(1))
               .andExpect(jsonPath("$.days[0].date").value("2027-01-01"))
               .andExpect(jsonPath("$.days[0].remaining").value(1));

        verify(dealSlotHoldService).availability(VENDOR_ID, Placement.HOMEPAGE, null, from, LocalDate.of(2027, 3, 31));
    }

    @Test
    void availabilityOfAnUnknownPlacementIsA400() throws Exception {
        mockMvc.perform(get("/api/vendor/deal-slots/availability")
                                .param("placement", "billboard")
                                .param("from", "2027-01-01")
                                .param("to", "2027-03-31")
                                .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest())
               .andExpect(jsonPath("$.constraintViolations[0]").value("placement: not a placement"));

        verifyNoInteractions(dealSlotHoldService);
    }
}
