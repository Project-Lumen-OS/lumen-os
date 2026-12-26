// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

/**
 * Where the user is in the wizard and the way that led there. The steps are numbers here; whether one is there at all, skips itself or
 * may be seen again is asked when it matters, for it changes while the wizard runs. Plain Java, host-tested.
 */
final class StepPath {
    private final int count;
    private final IntPredicate available, skips, again;
    private final Deque<Integer> behind = new ArrayDeque<>();
    private int at = -1;

    StepPath(int count, IntPredicate available, IntPredicate skips, IntPredicate again) {
        this.count = count;
        this.available = available;
        this.skips = skips;
        this.again = again;
    }

    /** The step on screen, -1 before the first one. */
    int at() { return at; }

    /** Goes to the next step that has something to do; the ones that skip themselves are told. False: this was the last one. */
    boolean next(IntConsumer skipped) {
        for (int i = at + 1; i < count; i++) {
            if (!available.test(i)) continue;
            if (skips.test(i)) { skipped.accept(i); continue; }
            if (at >= 0) behind.push(at);
            at = i;
            return true;
        }
        return false;
    }

    /** Goes to the step seen before; steps with nothing left to do are passed over. False: there is none. */
    boolean back() {
        while (!behind.isEmpty()) {
            int p = behind.pop();
            if (!available.test(p) || !again.test(p)) continue;
            at = p;
            return true;
        }
        return false;
    }

    /** Jumps to a step; BACK returns from it. */
    void jump(int to) {
        behind.push(at);
        at = to;
    }

    /**
     * Goes on where the wizard was when the power went (F9): at that step, or at the nearest earlier one that is available right now
     * (Google's needs the network, which nobody knows yet). False: from the start.
     */
    boolean resume(int stored) {
        int to = stored;
        while (to > 0 && !available.test(to)) to--;
        if (to <= 0) return false;
        for (int i = 0; i < to; i++) if (available.test(i) && !skips.test(i)) behind.push(i);
        at = to;
        return true;
    }
}
