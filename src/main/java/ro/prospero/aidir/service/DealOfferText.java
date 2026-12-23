package ro.prospero.aidir.service;

import ro.prospero.aidir.data.DealPayload.Offer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Map;

/**
 * A deal's offer in words, as the directory's deal cards put it: a port of {@code offerPreview} in aidir-fe
 * (src/components/deal-creation/offerPreview.ts), so a deal reads the same in a newsletter as on the site.
 * Where the site falls back to an example value for a field the vendor left empty, this says less instead.
 */
public final class DealOfferText {
    private static final Map<String, String> CURRENCY_SYMBOLS = Map.of("EUR", "€", "USD", "$", "GBP", "£");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private DealOfferText() {
    }

    /** "60% OFF for 12 months", "3 Months Free", "Lifetime Access for €49"; null when the offer says nothing yet. */
    public static String headline(Offer offer) {
        if (offer.offerType() == null) {
            return null;
        }
        return switch (offer.offerType()) {
            case PERCENTAGE -> offer.discountPercent() == null ? null
                    : offer.discountPercent() + "% OFF"
                      + (offer.discountMonths() == null ? "" : " for " + months(offer.discountMonths(), "month"));
            case FIXED -> offer.originalPrice() == null || offer.dealPrice() == null ? null
                    : money(offer, offer.originalPrice().subtract(offer.dealPrice())) + " OFF";
            case FREE_MONTHS -> offer.discountMonths() == null ? null : months(offer.discountMonths(), "Month") + " Free";
            case LIFETIME -> offer.dealPrice() == null ? null : "Lifetime Access for " + money(offer, offer.dealPrice());
            case TRIAL -> offer.trialDays() == null ? null : offer.trialDays() + "-Day Free Trial";
            case CREDITS -> credits(offer, "");
            case BONUS_CREDITS -> credits(offer, "Bonus ");
            case CUSTOM -> offer.customText() == null || offer.customText().isBlank() ? null : offer.customText().trim();
        };
    }

    /** What the offer is worth beside its headline: "Save €714.45", "Now €49", "Then €29/month", "€25 value". */
    public static String saving(Offer offer) {
        if (offer.offerType() == null) {
            return null;
        }
        return switch (offer.offerType()) {
            case PERCENTAGE -> offer.originalPrice() == null || offer.discountPercent() == null ? null
                    : "Save " + money(offer, offer.originalPrice()
                                                    .multiply(BigDecimal.valueOf(offer.discountPercent()))
                                                    .divide(HUNDRED, 2, RoundingMode.HALF_UP));
            case FIXED -> offer.dealPrice() == null ? null : "Now " + money(offer, offer.dealPrice());
            case FREE_MONTHS -> offer.originalPrice() == null || offer.discountMonths() == null ? null
                    : "Save " + money(offer, offer.originalPrice().multiply(BigDecimal.valueOf(offer.discountMonths())));
            case LIFETIME -> {
                Integer percent = DealDiscounts.percentOf(offer);
                yield percent == null ? null : "Save " + percent + "%";
            }
            case TRIAL -> offer.dealPrice() == null ? null
                    : "Then " + money(offer, offer.dealPrice()) + "/" + (offer.billingPeriod() == null ? "month" : offer.billingPeriod());
            case CREDITS, BONUS_CREDITS -> offer.estimatedValue() == null ? null : money(offer, offer.estimatedValue()) + " value";
            case CUSTOM -> null;
        };
    }

    private static String credits(Offer offer, String bonus) {
        if (offer.creditAmount() == null) {
            return null;
        }
        return "Get " + number(offer.creditAmount()) + " " + bonus + (offer.creditType() == null ? "Credits" : offer.creditType());
    }

    private static String months(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }

    /** As the site's {@code money}: the currency's symbol, thousands grouped, at most two decimals. */
    private static String money(Offer offer, BigDecimal amount) {
        String symbol = CURRENCY_SYMBOLS.getOrDefault(offer.currency() == null ? "EUR" : offer.currency(), "€");
        return symbol + number(amount);
    }

    private static String number(BigDecimal amount) {
        return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US)).format(amount);
    }
}
