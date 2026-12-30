// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.ArrayList;
import java.util.List;

/**
 * One axis of the lens shift on its way to a stored share of its travel ({@link LensSnapshot#shares}). The vendor takes a hall and says a share, and what lies between the
 * two is another line on each unit, axis and side: the share is 0 at the middle that the factory measured (halls from -170 to 460 on the units that were read), and an end
 * lies 1068 to 1772 halls from there. So the axis goes to a guess, and where it comes to rest is one more point of the line.
 */
final class ShareAxis {
    /** Halls for a hundredth as long as no two rests show it. */
    static final int HALLS = 13;
    /** No first guess is farther out: the nearest end that was read, 1068, leaves nothing to learn behind it. */
    static final int FIRST = 1000;
    /** The motor stops so many halls before its aim, on the side from which it comes (runAimHall of libxgimi). */
    static final int SHORT = 10;
    /** Two rests closer to each other than this say too little about the halls between them: a share has no digit behind the hundredth. */
    private static final int APART = 3, END = 100;
    /** So far the shares may disagree with the halls, and a middle lies nearer to hall 0 than the second one. */
    private static final int WRONG = 5, MIDDLE = 500, SIDE = 20;

    private final int want;
    /** Where the last aim brought the axis, or will: the hall that is worth keeping when its share is the right one. */
    private int hall;
    private boolean moved;
    /** {hall, share} of each rest. */
    private final List<int[]> rests = new ArrayList<>();

    /** {@code known}: the hall that had this share before, NONE = nobody knows. */
    ShareAxis(int want, int known) {
        this.want = want;
        this.hall = known;
    }

    int hall() { return hall; }

    /** The next aim for an axis that stands at the share {@code at}, NONE = the shares do not go with the halls, so nobody can aim. */
    int aim(int at) {
        int from = hall, way = want - at;
        if (moved) {
            if (disagrees(at)) return LensSnapshot.NONE;
            rests.add(new int[] {hall, at});
            hall = next();
            way = hall - from;
        } else if (hall == LensSnapshot.NONE) hall = Math.max(-FIRST, Math.min(FIRST, want * HALLS));
        moved = true;
        return Math.max(LensSnapshot.HALL_MIN, Math.min(LensSnapshot.HALL_MAX, hall + Integer.signum(way) * SHORT));
    }

    /** The axis went to the other side, or a higher hall has a lower share. */
    private boolean disagrees(int at) {
        if (Math.abs(hall) >= MIDDLE && Math.abs(at) >= SIDE && Integer.signum(hall) != Integer.signum(at)) return true;
        for (int[] r : rests) if (Integer.signum(hall - r[0]) * (at - r[1]) <= -WRONG) return true;
        return false;
    }

    /** By the line through the two rests nearest to the target, or by {@link #HALLS} as long as there is one, and never past a rest that is known to lie beyond it. */
    private int next() {
        int[] low = null, high = null;
        for (int[] r : rests) {
            if (r[1] < want && (low == null || r[0] > low[0])) low = r;
            if (r[1] > want && (high == null || r[0] < high[0])) high = r;
        }
        int[] near = nearest(want, 0), other = near == null ? null : nearest(near[1], APART);
        if (near == null) near = low == null ? high : low;
        double halls = other == null ? HALLS : (double) (near[0] - other[0]) / (near[1] - other[1]);
        int guess = near[0] + (int) Math.round((want - near[1]) * halls);
        return low == null || high == null || guess > low[0] && guess < high[0] ? guess : (low[0] + high[0]) / 2;
    }

    /** The rest nearest to the target of those whose share is {@code apart} from {@code share}. None at an end: the motor stopped there before it had come to its hall. */
    private int[] nearest(int share, int apart) {
        int[] best = null;
        for (int[] r : rests) {
            if (Math.abs(r[1]) == END || Math.abs(r[1] - share) < apart) continue;
            if (best == null || Math.abs(r[1] - want) < Math.abs(best[1] - want)) best = r;
        }
        return best;
    }
}
