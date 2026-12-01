// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * BACK on the HDMI viewer when no Lumen window is over it (a menu, popup or card takes its own BACK first). Stock
 * (xhplayer InputActivity.dispatchKeyEvent): BACK goes to the source while a CEC source on the port gives the picture,
 * else BACK leaves the input at its UP. The HDMI option "Back leaves the input" (Prefs.BACK_LEAVES, on by default =
 * stock): off, BACK never leaves the input, HOME still does; the source's own BACK over HDMI-CEC stays as stock.
 * A press counts only when the viewer saw its DOWN: a lone UP (its DOWN went to a window that has closed since) never
 * leaves. Plain Java, main thread.
 */
final class BackKey {
    /** The down time of the BACK press the viewer saw, -1 for none. */
    private long downTime = -1;

    /** A BACK DOWN reached the viewer; a repeat keeps the press it belongs to. */
    void down(long eventDownTime, int repeatCount) {
        if (repeatCount == 0) downTime = eventDownTime;
    }

    /**
     * A BACK UP (on the viewer, or one the source did not take): true when the input is left now. Only the UP of the
     * press whose DOWN the viewer saw, not cancelled, and only while Back leaves the input. The press is over after it.
     */
    boolean leaves(long eventDownTime, boolean canceled, boolean backLeaves) {
        boolean seen = downTime >= 0 && eventDownTime == downTime;
        if (seen) downTime = -1;
        return seen && !canceled && backLeaves;
    }
}
