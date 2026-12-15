package ro.prospero.aidir.endpoint;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.ToolPlacement;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The tool promotion form's slot routes. Only tool placements reach them: a deal placement is refused before
 * the service is asked, so a tool form can never hold a deal slot, and the deal routes refuse tool placements.
 */
class VendorToolPromoSlotEndpointTest extends EndpointSecurityTestBase {
    private static final UUID HOLD = UUID.fromString("6f1c2d64-6a51-4c39-9a6e-2b1f00c4d7aa");
    private static final LocalDate START = LocalDate.now().plusDays(20);
    private static final String HOLDS = "/api/vendor/tool-promo-slots/holds/" + HOLD;

    private static String holdBody(String placement) {
        return """
               {"category":null,"items":[{"placement":"%s","startDate":"%s","durationDays":7}]}
               """.formatted(placement, START);
    }

    @Test
    void aToolHoldReachesTheToolService() throws Exception {
        when(toolSlotHoldService.holdOnly(anyLong(), any(), any())).thenReturn(new SlotHoldDTO<>(
                null, null, false,
                List.of(new SlotHoldDTO.ItemStatus<>(ToolPlacement.HOME_DIRECTORY, SlotHoldDTO.Status.HELD,
                                                     List.of()))));

        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                          .content(holdBody("home-directory"))
                                          .cookie(signIn(VENDOR)))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.items[0].placement").value("home-directory"));

        verify(toolSlotHoldService).holdOnly(eq(1L), eq(HOLD), any());
        verifyNoInteractions(dealSlotHoldService);
    }

    @Test
    void aDealPlacementCannotBeHeldAsATool() throws Exception {
        mockMvc.perform(putWithCsrf(HOLDS).contentType(MediaType.APPLICATION_JSON)
                                          .content(holdBody("banner"))
                                          .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest());

        verifyNoInteractions(toolSlotHoldService, dealSlotHoldService);
    }

    @Test
    void aToolPlacementCannotBeHeldAsADeal() throws Exception {
        mockMvc.perform(putWithCsrf("/api/vendor/deal-slots/holds/" + HOLD).contentType(MediaType.APPLICATION_JSON)
                                                                            .content(holdBody("home-directory"))
                                                                            .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest());

        verifyNoInteractions(toolSlotHoldService, dealSlotHoldService);
    }

    @Test
    void theAvailabilityOfADealPlacementIsA400() throws Exception {
        mockMvc.perform(get("/api/vendor/tool-promo-slots/availability")
                                .param("placement", "banner")
                                .param("from", START.toString())
                                .param("to", START.plusDays(30).toString())
                                .cookie(signIn(VENDOR)))
               .andExpect(status().isBadRequest());

        verifyNoInteractions(toolSlotHoldService);
    }
}
