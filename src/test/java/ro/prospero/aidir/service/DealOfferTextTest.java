package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.DealPayload.Offer;
import ro.prospero.aidir.data.OfferType;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The wording of aidir-fe's offerPreview, for real values. */
class DealOfferTextTest {

    private static Offer offer(OfferType type, String currency, String original, String deal, Integer percent,
                               Integer months, Integer trialDays, String billingPeriod, String creditType,
                               String creditAmount, String estimatedValue, String customText) {
        return new Offer(type, currency, original == null ? null : new BigDecimal(original),
                         deal == null ? null : new BigDecimal(deal), percent, months, trialDays, billingPeriod, creditType,
                         creditAmount == null ? null : new BigDecimal(creditAmount),
                         estimatedValue == null ? null : new BigDecimal(estimatedValue), customText,
                         null, null, null, null, null);
    }

    @Test
    void aPercentageOfferSaysForHowLongAndWhatItSaves() {
        Offer offer = offer(OfferType.PERCENTAGE, "EUR", "1299", null, 55, 12, null, null, null, null, null, null);

        assertThat(DealOfferText.headline(offer)).isEqualTo("55% OFF for 12 months");
        assertThat(DealOfferText.saving(offer)).isEqualTo("Save €714.45");
    }

    @Test
    void aPercentageWithoutMonthsOrPriceSaysOnlyThePercentage() {
        Offer offer = offer(OfferType.PERCENTAGE, "USD", null, null, 40, null, null, null, null, null, null, null);

        assertThat(DealOfferText.headline(offer)).isEqualTo("40% OFF");
        assertThat(DealOfferText.saving(offer)).isNull();
    }

    @Test
    void priceOffersUseTheCurrencysSymbol() {
        Offer fixed = offer(OfferType.FIXED, "GBP", "149", "49", null, null, null, null, null, null, null, null);
        Offer lifetime = offer(OfferType.LIFETIME, "USD", "1499", "249", null, null, null, null, null, null, null, null);

        assertThat(DealOfferText.headline(fixed)).isEqualTo("£100 OFF");
        assertThat(DealOfferText.saving(fixed)).isEqualTo("Now £49");
        assertThat(DealOfferText.headline(lifetime)).isEqualTo("Lifetime Access for $249");
        assertThat(DealOfferText.saving(lifetime)).isEqualTo("Save 83%");
    }

    @Test
    void timeAndCreditOffersAreCountedOut() {
        assertThat(DealOfferText.headline(offer(OfferType.FREE_MONTHS, "EUR", "29", null, null, 1, null, null, null, null, null, null)))
                .isEqualTo("1 Month Free");
        assertThat(DealOfferText.saving(offer(OfferType.FREE_MONTHS, "EUR", "29", null, null, 3, null, null, null, null, null, null)))
                .isEqualTo("Save €87");
        Offer trial = offer(OfferType.TRIAL, "EUR", null, "19.5", null, null, 30, "year", null, null, null, null);
        assertThat(DealOfferText.headline(trial)).isEqualTo("30-Day Free Trial");
        assertThat(DealOfferText.saving(trial)).isEqualTo("Then €19.5/year");
        Offer bonus = offer(OfferType.BONUS_CREDITS, "EUR", null, null, null, null, null, null, "API Calls", "10000", "25", null);
        assertThat(DealOfferText.headline(bonus)).isEqualTo("Get 10,000 Bonus API Calls");
        assertThat(DealOfferText.saving(bonus)).isEqualTo("€25 value");
    }

    @Test
    void aCustomOfferIsItsOwnWordsAndAnUnfinishedOneSaysNothing() {
        assertThat(DealOfferText.headline(offer(OfferType.CUSTOM, null, null, null, null, null, null, null, null, null, null,
                                                " 3 Months Free with an Annual Plan "))).isEqualTo("3 Months Free with an Annual Plan");
        assertThat(DealOfferText.headline(offer(null, null, null, null, null, null, null, null, null, null, null, null))).isNull();
        assertThat(DealOfferText.headline(offer(OfferType.FIXED, "EUR", "149", null, null, null, null, null, null, null, null, null))).isNull();
    }
}
