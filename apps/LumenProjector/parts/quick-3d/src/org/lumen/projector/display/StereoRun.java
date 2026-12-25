// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import org.lumen.menu.ThreeDMode;

/**
 * The one run of 3D, the same on every projector with 3D: the refusals of the family's stock, its call, the read-back after
 * the vendor's black frame ({@link #SETTLE_MS}), what the family does around 3D ({@link Unit#shown}), and while 3D is on a
 * look every {@link #WATCH_MS} whether a video still plays. No XGIMI vendor turns 3D off when the video ends (libporting
 * PlatformPanel::isAutoClose3DEnable returns 0 on the Z9X, the X50 and the RS30): without the watch the menus and the home
 * screen would stay split.
 *
 * <p>Whoever changes 3D calls {@link #set} and, SETTLE_MS later, hands the mode it reads to {@link #seen}. Every other read
 * of the mode may go to {@link #seen} too: it starts the watch over a 3D that somebody else turned on. A mode that could not
 * be read is unknown, never off. Plain Java, any thread that may call the vendor.
 */
public final class StereoRun {
    /** The vendor blacks the picture while it switches, and its read-back means something only after that. */
    public static final long SETTLE_MS = 1_500;
    public static final long WATCH_MS = 5_000;
    /** {@link #set}: every refusal passed, and the vendor did not take the mode. */
    public static final String NOT_TAKEN = "not_taken";

    /** 3D of one family. */
    public interface Unit {
        /**
         * Why {@code want} (never Off, which nothing refuses) cannot start now, in the family's words; null when its call may
         * go out, with everything already off that has to be off before it.
         */
        String ready(ThreeDMode want) throws Exception;

        /** The stock's call of {@code mode}; whether the vendor took it. */
        boolean send(ThreeDMode mode) throws Exception;

        /** The vendor did not take the mode: what {@link #ready} switched off for it comes back. */
        default void notTaken() {}

        /** The mode on screen, null when it could not be read. */
        ThreeDMode read();

        boolean videoPlaying() throws Exception;

        /** The mode on screen was read: what goes on and off with 3D follows it. A failure is tried again with the watch. */
        void shown(ThreeDMode now) throws Exception;

        /** 3D ended without {@link #set}: whoever shows the mode reads it again. */
        void ended();

        /** Runs {@code step} {@code ms} later on a thread for vendor calls, also while the vendor is away. */
        void later(Runnable step, long ms);
    }

    private final Unit unit;
    private boolean watching;
    /** A call went out, and nothing was read since. */
    private boolean switching;
    /** 3D is on, or not everything came back after it. */
    private boolean open;

    public StereoRun(Unit unit) {
        this.unit = unit;
    }

    /** Sends {@code want}: null when the vendor took it, {@link #NOT_TAKEN}, or the family's reason (nothing was sent then). */
    public synchronized String set(ThreeDMode want) throws Exception {
        if (want.on()) {
            String no = unit.ready(want);
            if (no != null) return no;
        }
        switching = true;
        if (unit.send(want)) return null;
        if (want.on()) unit.notTaken();
        return NOT_TAKEN;
    }

    /** The mode was read just now, null when that failed. */
    public synchronized void seen(ThreeDMode now) {
        if (now != null) open = !show(now) || now.on();
        else if (switching) open = true;
        switching = false;
        if (open) watch();
    }

    private boolean show(ThreeDMode now) {
        try {
            unit.shown(now);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void watch() {
        if (watching) return;
        watching = true;
        unit.later(this::look, WATCH_MS);
    }

    private void look() {
        if (over()) unit.ended();
    }

    /** One look of the watch: whether 3D is over. */
    private synchronized boolean over() {
        watching = false;
        if (!open) return false;
        if (switching) {                       // the vendor is in the middle of a switch: its read-back comes first
            switching = false;
            watch();
            return false;
        }
        ThreeDMode now = unit.read();
        if (now == ThreeDMode.OFF) {           // the vendor ended it (another input, another signal)
            seen(now);
            return !open;
        }
        if (now == null || !videoOver()) {
            watch();
            return false;
        }
        switching = true;
        unit.later(this::settled, SETTLE_MS);
        return false;
    }

    /** No video plays any more, and the vendor took Off. */
    private boolean videoOver() {
        try {
            return !unit.videoPlaying() && unit.send(ThreeDMode.OFF);
        } catch (Exception e) {
            return false;
        }
    }

    private void settled() {
        ThreeDMode now = unit.read();
        seen(now);
        if (now == ThreeDMode.OFF) unit.ended();
    }
}
