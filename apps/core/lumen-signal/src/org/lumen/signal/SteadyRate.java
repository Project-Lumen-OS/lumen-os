// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

/**
 * The input rate that may be shown. The vendor's getHdmiInfo rate is the receiver's measurement (its vsync period, or the
 * pixel clock over htotal x vtotal), so during a mode switch, and frame by frame under VRR, it can read a rate no source
 * sends (a tester saw "133 Hz" once in game mode on the Z9X HB, 2026-11-19). So the nominal rate of the timing table shows
 * ({@link Rate#nominal}), and a new rate only once the reads agree:
 * <ul>
 *   <li>the first read of a signal shows at once when it is a table rate (a signal starts with the vendor's "stable"
 *       event, or with somebody who asks);</li>
 *   <li>later, a table rate other than the one shown shows once two reads in a row agree on it; while the size changed
 *       too, the line shows the size alone meanwhile, else the old rate stays;</li>
 *   <li>a read outside the table shows only after three reads in a row agree on it (a PC timing the table lacks);</li>
 *   <li>with VRR on, reads that keep moving show "VRR" instead of a number; a rate that holds for two reads shows.</li>
 * </ul>
 * One object per signal ({@link SignalState}). Plain Java, host tested (SignalTest).
 */
final class SteadyRate {
    /** Agreeing reads before a new rate shows: a table rate, a rate outside the table. */
    static final int TABLE_READS = 2, OTHER_READS = 3;
    /** The next read while a rate waits for its confirmation (the card reads its items every 2 s otherwise). */
    static final long CONFIRM_MS = 700L;

    private Rate shown = Rate.NONE, candidate = Rate.NONE;
    private int agree, width, height;
    private boolean first = true, vrrMoving;

    /** What to show for one read: {@code w} x {@code h} at {@code read} (none = no signal), {@code vrr} = VRR runs now. */
    Rate next(int w, int h, Rate read, boolean vrr) {
        boolean start = first;
        first = false;
        if (!read.known() || w <= 0 || h <= 0) {
            shown = candidate = Rate.NONE;
            agree = width = height = 0;
            vrrMoving = false;
            return shown;
        }
        boolean resized = w != width || h != height;
        width = w;
        height = h;
        if (shown.known() && !resized && read.same(shown)) return settled(shown);
        Rate nominal = read.nominal();
        if (start && nominal.known() && !vrr) return settled(nominal);
        if (candidate.known() && read.same(candidate)) agree++;
        else { candidate = read; agree = 1; }
        Rate named = candidate.nominal();
        if (agree >= (named.known() ? TABLE_READS : OTHER_READS)) return settled(named.known() ? named : candidate);
        vrrMoving = vrr;
        if (vrr || resized) shown = Rate.NONE;
        return shown;
    }

    private Rate settled(Rate r) {
        shown = r;
        candidate = Rate.NONE;
        agree = 0;
        vrrMoving = false;
        return shown;
    }

    /** VRR runs and the last reads moved: the card says "VRR" instead of a rate. */
    boolean vrrMoving() { return vrrMoving; }

    /** A rate waits for its confirmation: read the input again soon ({@link #CONFIRM_MS}). */
    boolean pending() { return candidate.known(); }
}
