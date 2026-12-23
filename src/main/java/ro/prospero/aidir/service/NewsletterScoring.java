package ro.prospero.aidir.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * A candidate's composite score: the weighted mean of the dimensions it was scored on, over those its target
 * weighs above zero. A dimension the candidate has no value for counts neither way, so adding a dimension
 * leaves every composite as it was until editors score it, and a candidate scored on nothing that counts has
 * no composite at all.
 */
public final class NewsletterScoring {
    private NewsletterScoring() {
    }

    /**
     * @param values  0-100, by dimension code
     * @param weights by dimension code; a dimension missing here weighs zero
     * @return the composite to two decimals, or null
     */
    public static BigDecimal composite(Map<String, Integer> values, Map<String, BigDecimal> weights) {
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (Map.Entry<String, Integer> value : values.entrySet()) {
            BigDecimal weight = weights.getOrDefault(value.getKey(), BigDecimal.ZERO);
            if (weight.signum() > 0) {
                weighted = weighted.add(weight.multiply(BigDecimal.valueOf(value.getValue())));
                totalWeight = totalWeight.add(weight);
            }
        }
        return totalWeight.signum() == 0 ? null : weighted.divide(totalWeight, 2, RoundingMode.HALF_UP);
    }
}
