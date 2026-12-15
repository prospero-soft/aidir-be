package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.service.PromoHoldRules.HoldWindow;

import java.time.Duration;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class PromoHoldRulesTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-10-12T10:00:00Z");
    private static final Duration TTL = Duration.ofMinutes(20);
    private static final Duration CAP = Duration.ofMinutes(60);

    @Test
    void aNewHoldLastsTheTtl() {
        HoldWindow window = PromoHoldRules.next(null, NOW, TTL, CAP);

        assertThat(window.startedAt()).isEqualTo(NOW);
        assertThat(window.expiresAt()).isEqualTo(NOW.plusMinutes(20));
        assertThat(window.cappedBy(CAP)).isFalse();
    }

    @Test
    void renewingALiveHoldKeepsWhenItStarted() {
        HoldWindow taken = PromoHoldRules.next(null, NOW, TTL, CAP);

        HoldWindow renewed = PromoHoldRules.next(taken, NOW.plusMinutes(15), TTL, CAP);

        assertThat(renewed.startedAt()).isEqualTo(NOW);
        assertThat(renewed.expiresAt()).isEqualTo(NOW.plusMinutes(35));
    }

    @Test
    void renewingNearTheCapStopsAtIt() {
        HoldWindow live = new HoldWindow(NOW, NOW.plusMinutes(55));

        HoldWindow renewed = PromoHoldRules.next(live, NOW.plusMinutes(50), TTL, CAP);

        assertThat(renewed.expiresAt()).isEqualTo(NOW.plusMinutes(60));
        assertThat(renewed.cappedBy(CAP)).isTrue();
    }

    @Test
    void aLapsedHoldAskedForAgainStartsOver() {
        HoldWindow lapsed = new HoldWindow(NOW, NOW.plusMinutes(20));
        OffsetDateTime later = NOW.plusMinutes(45);

        HoldWindow taken = PromoHoldRules.next(lapsed, later, TTL, CAP);

        assertThat(taken.startedAt()).isEqualTo(later);
        assertThat(taken.expiresAt()).isEqualTo(later.plusMinutes(20));
    }

    @Test
    void aHoldHasLapsedFromTheInstantItExpires() {
        HoldWindow window = new HoldWindow(NOW, NOW.plusMinutes(20));

        assertThat(window.liveAt(NOW.plusMinutes(20).minusNanos(1))).isTrue();
        assertThat(window.liveAt(NOW.plusMinutes(20))).isFalse();
    }
}
