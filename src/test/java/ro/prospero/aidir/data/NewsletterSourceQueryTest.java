package ro.prospero.aidir.data;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

class NewsletterSourceQueryTest {

    private static NewsletterSourceQuery of(Map<String, List<String>> params) {
        return NewsletterSourceQuery.of(NewsletterContentKind.TOOL, null, params, null, null, null, null, null, null,
                                        null, null);
    }

    @Test
    void anEmptyRequestHidesTheLibraryAndShowsTheNewestFirst() {
        NewsletterSourceQuery query = of(Map.of());

        assertThat(query.hideInLibrary()).isTrue();
        assertThat(query.sort()).isEqualTo(NewsletterSourceSort.NEWEST);
        assertThat(query.filters()).isEmpty();
        assertThat(query.page()).isZero();
        assertThat(query.size()).isEqualTo(NewsletterSourceQuery.DEFAULT_SIZE);
    }

    @Test
    void theRequestsOwnParametersAreNotTakenForFacets() {
        Map<String, List<String>> params = new LinkedHashMap<>();
        params.put("kind", List.of("tool"));
        params.put("q", List.of("agents"));
        params.put("new", List.of("30"));
        params.put("window", List.of("running"));
        params.put("tag", List.of("writing"));

        assertThat(of(params).filters()).containsOnly(entry("tag", List.of("writing")));
    }

    @Test
    void blankAndRepeatedValuesAreDroppedAndAFacetLeftWithNoneIsLeftOut() {
        Map<String, List<String>> params = new LinkedHashMap<>();
        params.put("tag", Arrays.asList(" writing ", "writing", "", null, "seo"));
        params.put("integration", List.of(" "));

        NewsletterSourceQuery query = of(params);

        assertThat(query.filters()).containsOnly(entry("tag", List.of("writing", "seo")));
        assertThat(query.selected("integration")).isEmpty();
    }

    @Test
    void numbersAreClampedAndNonPositiveOnesMeanNoFilter() {
        NewsletterSourceQuery query = NewsletterSourceQuery.of(NewsletterContentKind.DEAL, "  ", Map.of(), 0, null, false,
                                                               -3, null, 250, -1, 500);

        assertThat(query.query()).isNull();
        assertThat(query.newWithinDays()).isNull();
        assertThat(query.restDays()).isNull();
        assertThat(query.minDiscount()).isEqualTo(100);
        assertThat(query.hideInLibrary()).isFalse();
        assertThat(query.page()).isZero();
        assertThat(query.size()).isEqualTo(NewsletterSourceQuery.MAX_SIZE);
    }
}
