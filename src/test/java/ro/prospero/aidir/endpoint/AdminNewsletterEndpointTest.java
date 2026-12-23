package ro.prospero.aidir.endpoint;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import ro.prospero.aidir.data.NewsletterBulkAddResult;
import ro.prospero.aidir.data.NewsletterCandidateBulkPayload;
import ro.prospero.aidir.data.NewsletterCandidatePage;
import ro.prospero.aidir.data.NewsletterCandidatePayload;
import ro.prospero.aidir.data.NewsletterCandidateQuery;
import ro.prospero.aidir.data.NewsletterCandidateSort;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterDealWindow;
import ro.prospero.aidir.data.NewsletterFeatureScope;
import ro.prospero.aidir.data.NewsletterFeaturedFilter;
import ro.prospero.aidir.data.NewsletterSourcePage;
import ro.prospero.aidir.data.NewsletterSourceQuery;
import ro.prospero.aidir.data.NewsletterSourceSort;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The newsletter libraries are the editors': a vendor cannot read or change them, and scores are validated. */
class AdminNewsletterEndpointTest extends EndpointSecurityTestBase {
    private static final long ADMIN_ID = 2L;
    private static final String CANDIDATES = "/api/admin/newsletter/targets/ai-tools/candidates";

    @Test
    void theAdminAddsContentToALibrary() throws Exception {
        mockMvc.perform(postWithCsrf(CANDIDATES).contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"kind\":\"tool\",\"contentId\":5,\"scores\":{\"relevance\":80},"
                                                         + "\"note\":\"Fits the AI writing theme\"}")
                                                .cookie(signIn(ADMIN)))
               .andExpect(status().isCreated());

        verify(newsletterCurationService).add(ADMIN_ID, "ai-tools",
                                              new NewsletterCandidatePayload(NewsletterContentKind.TOOL, 5L,
                                                                             Map.of("relevance", 80),
                                                                             "Fits the AI writing theme"));
    }

    @Test
    void aScoreOutsideZeroToAHundredIsRefusedBeforeTheServiceIsAsked() throws Exception {
        mockMvc.perform(postWithCsrf(CANDIDATES).contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"kind\":\"tool\",\"contentId\":5,\"scores\":{\"relevance\":101}}")
                                                .cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verify(newsletterCurationService, never()).add(anyLong(), anyString(), any());
    }

    @Test
    void theLibraryFiltersAreBoundFromTheQuery() throws Exception {
        NewsletterCandidateQuery query = NewsletterCandidateQuery.of(NewsletterContentKind.DEAL, null,
                                                                     NewsletterFeaturedFilter.NEVER, 30,
                                                                     NewsletterFeatureScope.ALL, true, 50,
                                                                     NewsletterCandidateSort.FEATURED, null, null);
        when(newsletterCurationService.candidates("ai-tools", query))
                .thenReturn(new NewsletterCandidatePage(List.of(), 0, 0, query.size()));

        mockMvc.perform(get(CANDIDATES + "?kind=deal&featured=never&restDays=30&scope=all&hidePlanned=true"
                            + "&minScore=50&sort=featured")
                                .cookie(signIn(ADMIN)))
               .andExpect(status().isOk());

        verify(newsletterCurationService).candidates("ai-tools", query);
    }

    @Test
    void thePickerNeedsAKind() throws Exception {
        mockMvc.perform(get("/api/admin/newsletter/targets/ai-tools/sources").cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verifyNoInteractions(newsletterCurationService);
    }

    @Test
    void thePickersFacetsAndOptionsAreBoundFromTheQuery() throws Exception {
        when(newsletterCurationService.sources(eq("ai-tools"), any()))
                .thenReturn(new NewsletterSourcePage(List.of(), 0, 0, NewsletterSourceQuery.DEFAULT_SIZE, Map.of()));

        mockMvc.perform(get("/api/admin/newsletter/targets/ai-tools/sources?kind=tool&q=agents&tag=writing&tag=seo"
                            + "&integration=Slack&new=30&sort=oldest&hideInLibrary=false&restDays=14&page=2")
                                .cookie(signIn(ADMIN)))
               .andExpect(status().isOk());

        ArgumentCaptor<NewsletterSourceQuery> query = ArgumentCaptor.forClass(NewsletterSourceQuery.class);
        verify(newsletterCurationService).sources(eq("ai-tools"), query.capture());
        NewsletterSourceQuery bound = query.getValue();
        assertThat(bound.kind()).isEqualTo(NewsletterContentKind.TOOL);
        assertThat(bound.query()).isEqualTo("agents");
        assertThat(bound.filters()).containsOnly(entry("tag", List.of("writing", "seo")),
                                                 entry("integration", List.of("Slack")));
        assertThat(bound.newWithinDays()).isEqualTo(30);
        assertThat(bound.sort()).isEqualTo(NewsletterSourceSort.OLDEST);
        assertThat(bound.hideInLibrary()).isFalse();
        assertThat(bound.restDays()).isEqualTo(14);
        assertThat(bound.page()).isEqualTo(2);
    }

    @Test
    void theDealOptionsAreBound() throws Exception {
        when(newsletterCurationService.sources(eq("ai-deals"), any()))
                .thenReturn(new NewsletterSourcePage(List.of(), 0, 0, NewsletterSourceQuery.DEFAULT_SIZE, Map.of()));

        mockMvc.perform(get("/api/admin/newsletter/targets/ai-deals/sources?kind=deal&window=upcoming&minDiscount=25")
                                .cookie(signIn(ADMIN)))
               .andExpect(status().isOk());

        ArgumentCaptor<NewsletterSourceQuery> query = ArgumentCaptor.forClass(NewsletterSourceQuery.class);
        verify(newsletterCurationService).sources(eq("ai-deals"), query.capture());
        assertThat(query.getValue().dealWindow()).isEqualTo(NewsletterDealWindow.UPCOMING);
        assertThat(query.getValue().minDiscount()).isEqualTo(25);
        assertThat(query.getValue().filters()).isEmpty();
    }

    @Test
    void theAdminAddsSeveralItemsAtOnce() throws Exception {
        when(newsletterCurationService.addAll(eq(ADMIN_ID), eq("ai-tools"), any()))
                .thenReturn(new NewsletterBulkAddResult(List.of(), List.of("Scribe is already in the library")));

        mockMvc.perform(postWithCsrf(CANDIDATES + "/bulk").contentType(MediaType.APPLICATION_JSON)
                                                          .content("{\"kind\":\"tool\",\"contentIds\":[5,6],"
                                                                   + "\"scores\":{\"relevance\":70}}")
                                                          .cookie(signIn(ADMIN)))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.skipped[0]").value("Scribe is already in the library"));

        verify(newsletterCurationService).addAll(ADMIN_ID, "ai-tools",
                                                 new NewsletterCandidateBulkPayload(NewsletterContentKind.TOOL,
                                                                                    List.of(5L, 6L),
                                                                                    Map.of("relevance", 70), null));
    }

    @Test
    void aBulkAddOfNothingOrTooMuchIsRefusedBeforeTheServiceIsAsked() throws Exception {
        String tooMany = IntStream.rangeClosed(1, 51).mapToObj(String::valueOf).collect(Collectors.joining(","));
        for (String ids : List.of("", tooMany)) {
            mockMvc.perform(postWithCsrf(CANDIDATES + "/bulk").contentType(MediaType.APPLICATION_JSON)
                                                              .content("{\"kind\":\"tool\",\"contentIds\":[" + ids + "],"
                                                                       + "\"scores\":{}}")
                                                              .cookie(signIn(ADMIN)))
                   .andExpect(status().isBadRequest());
        }
        mockMvc.perform(postWithCsrf(CANDIDATES + "/bulk").contentType(MediaType.APPLICATION_JSON)
                                                          .content("{\"kind\":\"tool\",\"contentIds\":[1],"
                                                                   + "\"scores\":{\"relevance\":-1}}")
                                                          .cookie(signIn(ADMIN)))
               .andExpect(status().isBadRequest());

        verify(newsletterCurationService, never()).addAll(anyLong(), anyString(), any());
    }

    @Test
    void aVendorCannotBulkAdd() throws Exception {
        mockMvc.perform(postWithCsrf(CANDIDATES + "/bulk").contentType(MediaType.APPLICATION_JSON)
                                                          .content("{\"kind\":\"tool\",\"contentIds\":[1],\"scores\":{}}")
                                                          .cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());

        verifyNoInteractions(newsletterCurationService);
    }

    @Test
    void aVendorCannotSeeOrChangeTheLibraries() throws Exception {
        mockMvc.perform(get(CANDIDATES).cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());
        mockMvc.perform(postWithCsrf(CANDIDATES).contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"kind\":\"tool\",\"contentId\":5,\"scores\":{}}")
                                                .cookie(signIn(VENDOR)))
               .andExpect(status().isForbidden());

        verifyNoInteractions(newsletterCurationService);
    }
}
