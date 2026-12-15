package ro.prospero.aidir.service;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * How long a purchase form's hold on promo positions lasts. Every change to what the form picked, and every
 * save, renews the hold for {@code ttl}, but never past {@code cap} from when it was first taken.
 *
 * <p>A hold that has lapsed and is asked for again starts over, after the capacity has been checked again.
 * So the cap bounds one sitting, not a vendor who keeps coming back; what stops that is having to pay.
 */
public final class PromoHoldRules {
    private PromoHoldRules() {
    }

    public record HoldWindow(OffsetDateTime startedAt, OffsetDateTime expiresAt) {
        /** Lapsed from the instant it expires. */
        public boolean liveAt(OffsetDateTime now) {
            return expiresAt.isAfter(now);
        }

        /** Renewing it can no longer move its expiry. */
        public boolean cappedBy(Duration cap) {
            return !expiresAt.isBefore(startedAt.plus(cap));
        }
    }

    /** @param current the hold as stored, or null for a hold not taken yet */
    public static HoldWindow next(HoldWindow current, OffsetDateTime now, Duration ttl, Duration cap) {
        OffsetDateTime started = current != null && current.liveAt(now) ? current.startedAt() : now;
        OffsetDateTime renewed = now.plus(ttl);
        OffsetDateTime capped = started.plus(cap);
        return new HoldWindow(started, renewed.isBefore(capped) ? renewed : capped);
    }
}
