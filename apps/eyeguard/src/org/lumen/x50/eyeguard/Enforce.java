// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The fail-safe action itself (pure, host-tested with a fake HAL). Nothing here writes a vendor setting.
 *
 * Vendor modes (DisplayManager 127 getHumanDetectMode, stock X50 SystemUI and settings, gsi-stock analysis
 * the design notes E.2): 0 = EYE_PROTECT_DEFAULT_MODE, "eye follow": the picture keeps running and nativeui
 * draws a black silhouette over the person; 1 = EYE_PROTECT_SAFE_MODE, "be at ease": the vendor covers the whole
 * picture itself (no drawer needed). The mode is the user's choice and the vendor keeps it outside /data (Env key
 * hd_cutout_mask_mod, written by 126 setHumanDetectMode, gsi-stock analysis), so this app only READS it:
 * with the drawer down, mode 1 needs nothing ({@link EnforceResult#ALREADY_SAFE}), any other value is eye follow without a
 * mask ({@link EnforceResult#EYE_FOLLOW}) and {@link Guard} blanks the picture instead.
 *
 * Blank: the picture is covered by this app's own full-screen black window ({@link Cover}): {@link Hal#pictureShown},
 * if shown {@link Hal#coverPicture}, then {@link Hal#pictureShown} again, which must read covered. The cover is no
 * vendor state: it lives in this process and is gone after a reboot. The mode is read for the log only. The first
 * read is kept in {@link Outcome#lightBefore} (true = the picture was shown).
 *
 * Restore ({@link #restore}): only to undo this app's own blank, once {@link Guard} has seen detection armed again
 * with the drawer running. If the picture is covered, {@link Hal#uncoverPicture}, then {@link Hal#pictureShown}
 * again, which must read shown.
 */
final class Enforce {
    /** EYE_PROTECT_DEFAULT_MODE: eye follow (needs the drawer). */
    static final int EYE_FOLLOW_MODE = 0;
    /** EYE_PROTECT_SAFE_MODE: full screen. Read, never written. */
    static final int SAFE_MODE = 1;

    /** One vendor getter (Gmpf) and the cover (Cover). Any exception = no answer. */
    interface Hal {
        /** DisplayManager 127 getHumanDetectMode (read only). */
        int mode() throws Exception;

        /** true = the picture is shown (this app's cover is not on screen). */
        boolean pictureShown() throws Exception;

        /** Put this app's full-screen black cover on screen. */
        boolean coverPicture() throws Exception;

        /** Take this app's cover away (only {@link #restore}). */
        boolean uncoverPicture() throws Exception;
    }

    /** Result plus the details for the log. */
    static final class Outcome {
        final EnforceResult result;
        final String detail;
        /** blank only: what the first read gave (true = picture shown) before the cover, null when not read */
        final Boolean lightBefore;

        Outcome(EnforceResult result, String detail) {
            this(result, detail, null);
        }

        Outcome(EnforceResult result, String detail, Boolean lightBefore) {
            this.result = result;
            this.detail = detail;
            this.lightBefore = lightBefore;
        }

        @Override public String toString() {
            return result + " (" + detail + ")";
        }
    }

    private Enforce() {}

    static Outcome run(Hal hal) {
        return run(hal, false);
    }

    /** blank: cover the picture (the mode only read for the log); otherwise read the mode. */
    static Outcome run(Hal hal, boolean blank) {
        if (!blank) return mode(hal);
        Outcome l = cover(hal);
        return new Outcome(l.result, "cover: " + l.detail + "; mode: " + modeLog(hal), l.lightBefore);
    }

    /**
     * Undo the blank: the cover is this app's own window, so it always goes (what was read before the blank does not
     * matter). SWITCHED = removed and the picture reads shown, ALREADY_SAFE = the picture is shown already.
     */
    static Outcome restore(Hal hal) {
        boolean now;
        try {
            now = hal.pictureShown();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "cover: read: " + t);
        }
        if (now) return new Outcome(EnforceResult.ALREADY_SAFE, "cover: picture shown");
        boolean ok;
        try {
            ok = hal.uncoverPicture();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "cover: on, remove: " + t);
        }
        boolean after;
        try {
            after = hal.pictureShown();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "cover: on, remove -> " + ok + ", read again: " + t);
        }
        String d = "cover: on, remove -> " + ok + ", picture " + (after ? "shown" : "covered");
        return new Outcome(ok && after ? EnforceResult.SWITCHED : EnforceResult.NOT_ACCEPTED, d);
    }

    private static Outcome cover(Hal hal) {
        boolean before;
        try {
            before = hal.pictureShown();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "read: " + t);
        }
        if (!before) return new Outcome(EnforceResult.ALREADY_SAFE, "picture covered", false);
        boolean ok;
        try {
            ok = hal.coverPicture();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "picture shown, cover: " + t, true);
        }
        boolean after;
        try {
            after = hal.pictureShown();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "picture shown, cover -> " + ok + ", read again: " + t, true);
        }
        String d = "picture shown, cover -> " + ok + ", picture " + (after ? "shown" : "covered");
        return new Outcome(ok && !after ? EnforceResult.SWITCHED : EnforceResult.NOT_ACCEPTED, d, true);
    }

    private static String modeLog(Hal hal) {
        try {
            return "127 -> " + hal.mode();
        } catch (Throwable t) {
            return "127 getHumanDetectMode: " + t;
        }
    }

    private static Outcome mode(Hal hal) {
        int m;
        try {
            m = hal.mode();
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, "127 getHumanDetectMode: " + t);
        }
        if (m == SAFE_MODE) return new Outcome(EnforceResult.ALREADY_SAFE, "127 -> " + m + " (full screen, the user's choice)");
        return new Outcome(EnforceResult.EYE_FOLLOW, "127 -> " + m + " (eye follow without a mask; the mode is not written)");
    }
}
