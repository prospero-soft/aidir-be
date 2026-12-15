package ro.prospero.aidir.service;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Which of a slot's bookings the site shows, quarter-hour by quarter-hour. The day is {@link #TURNS} turns,
 * and a booking with {@code shares} of a slot's {@code sharesPerPosition} is shown in exactly
 * {@code shares / sharesPerPosition} of them, spread through the day rather than in one block. A booking of a
 * whole position is shown in every turn, which is all a slot sold in whole positions ever has.
 *
 * <p>This is systematic sampling: the bookings are laid end to end on a line of {@code positions} positions of
 * length, each as long as its share of one position, and a turn shows the bookings under {@code positions}
 * points one position apart, from an offset that moves every turn. No booking is longer than one position,
 * so no two points land on the same booking, and a turn never shows a buyer twice. Bookings past the end of
 * the line - more than a day has room for, after its positions were lowered - are never shown.
 *
 * <p>The offsets are the 96 points {@code (k + 0.5) / 96} of a position, each used once a day. That is what
 * makes the share exact: a slot's shares per position divide 96, so {@code shares / sharesPerPosition} covers
 * exactly that fraction of the points. The turns take them in the order {@code k = t * 59 mod 96}: 59 has no factor in
 * common with 96, so every {@code k} comes up once, and it is close to {@code 96 / φ} (φ being the golden
 * ratio), which puts each new offset in the widest gap the earlier ones left. A booking's turns are then
 * spread evenly through the day; taking the offsets in plain order would give each booking one solid run of
 * hours instead.
 */
public final class PromoRotation {
    /** The quarter-hours of a day. {@code promo_slot.shares_per_position} must divide it. */
    public static final int TURNS = 96;
    private static final int STRIDE = 59;
    private static final int MINUTES_PER_TURN = 24 * 60 / TURNS;
    /** One position, in the half-turns the points are placed at: an even length, and odd points never sit on a boundary. */
    private static final int POSITION = 2 * TURNS;

    private PromoRotation() {
    }

    public static int turnOf(LocalTime time) {
        return (time.getHour() * 60 + time.getMinute()) / MINUTES_PER_TURN;
    }

    /**
     * @param shares            each booking's shares, in booking order
     * @param sharesPerPosition the slot's shares per position, which no booking's shares exceed
     * @param positions         how many the day shows at a time
     * @param turn              the quarter-hour, from {@link #turnOf}
     * @return the indexes into {@code shares} of the bookings shown, in the order of their positions
     */
    public static List<Integer> shown(List<Integer> shares, int sharesPerPosition, int positions, int turn) {
        if (TURNS % sharesPerPosition != 0) {
            throw new IllegalArgumentException("shares per position must divide " + TURNS + ", not "
                                               + sharesPerPosition);
        }
        int offset = 2 * (Math.floorMod(turn * STRIDE, TURNS)) + 1;
        int shareLength = POSITION / sharesPerPosition;

        List<Integer> shown = new ArrayList<>();
        int booking = 0;
        int end = shares.isEmpty() ? 0 : shares.getFirst() * shareLength;
        for (int position = 0; position < positions; position++) {
            int point = offset + position * POSITION;
            while (booking < shares.size() && end <= point) {
                booking++;
                if (booking < shares.size()) {
                    end += shares.get(booking) * shareLength;
                }
            }
            if (booking == shares.size()) {
                break;
            }
            shown.add(booking);
        }
        return shown;
    }
}
