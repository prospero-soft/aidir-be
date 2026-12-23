package ro.prospero.aidir.endpoint;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Editions are composed and reviewed by admins only, and what is sent with each step is validated first. */
class AdminNewsletterEditionEndpointTest extends EndpointSecurityTestBase {
    private static final long ADMIN_ID = 2L;
    private static final String EDITION = "/api/admin/newsletter/editions/4";

    @Test
    void theAdminSubmitsAndApprovesAsThemselves() throws Exception {
        mockMvc.perform(postWithCsrf(EDITION + "/submit").cookie(signIn(ADMIN)))
               .andExpect(status().isNoContent());
        mockMvc.perform(postWithCsrf(EDITION + "/approve").cookie(signIn(ADMIN)))
               .andExpect(status().isNoContent());

        verify(newsletterEditionService).submit(ADMIN_ID, 4L);
        verify(newsletterEditionService).approve(ADMIN_ID, 4L);
    }

    @Test
    void aChangeRequestNeedsANote() throws Exception {
        mockMvc.perform(postWithCsrf(EDITION + "/request-changes").contentType(MediaType.APPLICATION_JSON)
                                                                  .content("{\"note\":\" \"}")
                                                                  .cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verify(newsletterEditionService, never()).requestChanges(anyLong(), anyLong(), anyString());
    }

    @Test
    void aSaveWithoutATitleIsRefusedBeforeTheServiceIsAsked() throws Exception {
        mockMvc.perform(putWithCsrf(EDITION).contentType(MediaType.APPLICATION_JSON)
                                            .content("{\"title\":\"\",\"sections\":[]}")
                                            .cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verify(newsletterEditionService, never()).save(anyLong(), any());
    }

    @Test
    void editorialCopyIsValidatedAsAnArticleBodyIs() throws Exception {
        mockMvc.perform(putWithCsrf(EDITION).contentType(MediaType.APPLICATION_JSON)
                                            .content("{\"title\":\"Week 1\",\"sections\":[{\"code\":\"intro\","
                                                     + "\"copy\":{\"body\":[{\"kind\":\"heading\",\"text\":\"\"}]}}]}")
                                            .cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verify(newsletterEditionService, never()).save(anyLong(), any());
    }

    @Test
    void thePreviewIsHtml() throws Exception {
        when(newsletterEditionService.preview(4L)).thenReturn("<html><body>Issue</body></html>");

        mockMvc.perform(get(EDITION + "/preview").cookie(signIn(ADMIN)))
               .andExpect(status().isOk())
               .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
               .andExpect(content().string("<html><body>Issue</body></html>"));
    }

    @Test
    void aVendorCannotTouchEditions() throws Exception {
        mockMvc.perform(get(EDITION).cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());
        mockMvc.perform(postWithCsrf(EDITION + "/mark-sent").cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());

        verifyNoInteractions(newsletterEditionService);
    }
}
