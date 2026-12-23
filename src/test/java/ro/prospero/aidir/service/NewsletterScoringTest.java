package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NewsletterScoringTest {

    @Test
    void oneDimensionIsItsOwnComposite() {
        assertThat(NewsletterScoring.composite(Map.of("relevance", 73), Map.of("relevance", BigDecimal.ONE)))
                .isEqualByComparingTo("73.00");
    }

    @Test
    void dimensionsCountByTheirWeights() {
        BigDecimal composite = NewsletterScoring.composite(Map.of("relevance", 80, "timeliness", 20),
                                                           Map.of("relevance", new BigDecimal("3"),
                                                                  "timeliness", BigDecimal.ONE));

        assertThat(composite).isEqualByComparingTo("65.00");
    }

    @Test
    void anUnscoredDimensionCountsNeitherWay() {
        BigDecimal composite = NewsletterScoring.composite(Map.of("relevance", 60),
                                                           Map.of("relevance", BigDecimal.ONE,
                                                                  "timeliness", new BigDecimal("5")));

        assertThat(composite).isEqualByComparingTo("60.00");
    }

    @Test
    void aDimensionWeightedZeroOrNotWeightedAtAllIsLeftOut() {
        BigDecimal composite = NewsletterScoring.composite(Map.of("relevance", 40, "timeliness", 100, "audience", 0),
                                                           Map.of("relevance", BigDecimal.ONE,
                                                                  "timeliness", BigDecimal.ZERO));

        assertThat(composite).isEqualByComparingTo("40.00");
    }

    @Test
    void nothingThatCountsLeavesNoComposite() {
        assertThat(NewsletterScoring.composite(Map.of(), Map.of("relevance", BigDecimal.ONE))).isNull();
        assertThat(NewsletterScoring.composite(Map.of("timeliness", 90), Map.of("relevance", BigDecimal.ONE))).isNull();
    }

    @Test
    void theCompositeIsRoundedToTwoDecimals() {
        BigDecimal composite = NewsletterScoring.composite(Map.of("relevance", 100, "timeliness", 0, "audience", 0),
                                                           Map.of("relevance", BigDecimal.ONE,
                                                                  "timeliness", BigDecimal.ONE,
                                                                  "audience", BigDecimal.ONE));

        assertThat(composite).isEqualByComparingTo("33.33");
        assertThat(composite.scale()).isEqualTo(2);
    }
}
