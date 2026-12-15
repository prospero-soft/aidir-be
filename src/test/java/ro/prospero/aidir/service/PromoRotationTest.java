package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class PromoRotationTest {
    private static final int TURNS = PromoRotation.TURNS;

    /** How many turns of the day each booking is shown in. */
    private static Map<Integer, Integer> turnsShown(List<Integer> shares, int sharesPerPosition, int positions) {
        Map<Integer, Integer> shown = new HashMap<>();
        for (int turn = 0; turn < TURNS; turn++) {
            PromoRotation.shown(shares, sharesPerPosition, positions, turn)
                         .forEach(index -> shown.merge(index, 1, Integer::sum));
        }
        return shown;
    }

    @Test
    void wholePositionsAreAllShownInEveryTurnInBookingOrder() {
        for (int turn = 0; turn < TURNS; turn++) {
            assertThat(PromoRotation.shown(List.of(1, 1, 1), 1, 3, turn)).containsExactly(0, 1, 2);
        }
    }

    @Test
    void aDayNeverShowsMoreThanItsPositions() {
        assertThat(PromoRotation.shown(List.of(1, 1, 1, 1), 1, 2, 17)).containsExactly(0, 1);
        assertThat(PromoRotation.shown(List.of(1, 1), 1, 0, 17)).isEmpty();
    }

    @Test
    void eachBookingIsShownInExactlyItsShareOfTheDay() {
        // Two positions in quarters: a half, a quarter, then a whole one straddling the two positions, and a
        // quarter left unsold.
        List<Integer> shares = List.of(2, 1, 4);

        Map<Integer, Integer> shown = turnsShown(shares, 4, 2);

        assertThat(shown).containsExactlyInAnyOrderEntriesOf(Map.of(0, 48, 1, 24, 2, 96));
    }

    @Test
    void noTurnShowsABookingTwice() {
        List<Integer> shares = List.of(3, 2, 2, 1, 3, 1);

        for (int turn = 0; turn < TURNS; turn++) {
            List<Integer> shown = PromoRotation.shown(shares, 4, 3, turn);
            assertThat(shown).doesNotHaveDuplicates().hasSizeLessThanOrEqualTo(3);
        }
    }

    @Test
    void aBookingsTurnsAreSpreadThroughTheDayRatherThanBunched() {
        // Two halves of one position: within any six hours each is shown in close to half the turns.
        List<Integer> shares = List.of(1, 1);
        int window = TURNS / 4;

        for (int start = 0; start + window <= TURNS; start++) {
            long first = IntStream.range(start, start + window)
                                  .filter(turn -> PromoRotation.shown(shares, 2, 1, turn).equals(List.of(0)))
                                  .count();
            assertThat(first).isBetween((long) window / 2 - 2, (long) window / 2 + 2);
        }
    }

    @Test
    void theTurnIsTheQuarterHour() {
        assertThat(PromoRotation.turnOf(LocalTime.MIDNIGHT)).isZero();
        assertThat(PromoRotation.turnOf(LocalTime.of(0, 14, 59))).isZero();
        assertThat(PromoRotation.turnOf(LocalTime.of(12, 15))).isEqualTo(49);
        assertThat(PromoRotation.turnOf(LocalTime.of(23, 59))).isEqualTo(TURNS - 1);
    }
}
