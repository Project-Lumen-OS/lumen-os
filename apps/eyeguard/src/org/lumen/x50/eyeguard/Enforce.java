// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The fail-safe action itself (pure, host-tested with a fake HAL). Nothing here writes a vendor setting.
 *
 * Vendor modes (DisplayManager 127 getHumanDetectMode, stock X50 SystemUI and settings, stock analysis
 * the design notes E.2): 0 = EYE_PROTECT_DEFAULT_MODE, "eye follow": the picture keeps running and nativeui
 * draws a black silhouette over the person; 1 = EYE_PROTECT_SAFE_MODE, "be at ease": the vendor covers the whole
 * picture itself (no drawer needed). The mode is the user's choice and the vendor keeps it outside /data (Env key
 * hd_cutout_mask_mod, written by 126 setHumanDetectMode, stock analysis), so this app only READS it:
 * with the drawer down, mode 1 needs nothing ({@link EnforceResult#ALREADY_SAFE}), any other value is eye follow without a
 * mask ({@link EnforceResult#EYE_FOLLOW}) and {@link Guard} blanks the picture instead.
 *
 * Blank: the picture is covered by this app's own full-screen black window ({@link Cover}): {@link Hal#coverPicture},
 * then {@link Hal#pictureShown}, which must read covered. The cover is no vendor state: it lives in this process and is
 * gone after a reboot. The mode is read for the log only.
 *
 * Restore ({@link #restore}): only to undo this app's own blank, once {@link Guard} has seen detection armed again
 * with the drawer running: {@link Hal#uncoverPicture}, then {@link Hal#pictureShown}, which must read shown.
 *
 * Both say what is wanted each time, whatever is on screen at that moment: a window that Android starts late obeys what
 * was said last. What was on screen before only tells {@link EnforceResult#ALREADY_SAFE} from SWITCHED.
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

        /** true = the picture is shown (this app's blank is not on screen). */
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

        Outcome(EnforceResult result, String detail) {
            this.result = result;
            this.detail = detail;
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
        return new Outcome(l.result, "cover: " + l.detail + "; mode: " + modeLog(hal));
    }

    /** Undo the blank. SWITCHED = the cover is gone and the picture reads shown, ALREADY_SAFE = it was shown before. */
    static Outcome restore(Hal hal) {
        return turn(hal, true);
    }

    private static Outcome cover(Hal hal) {
        return turn(hal, false);
    }

    /** Show or cover the picture and read back. */
    private static Outcome turn(Hal hal, boolean show) {
        String did = "";
        try {
            boolean before = hal.pictureShown();
            did = "picture " + word(before) + (show ? ", remove" : ", cover");
            boolean ok = show ? hal.uncoverPicture() : hal.coverPicture();
            did += " -> " + ok;
            boolean after = hal.pictureShown();
            did += ", picture " + word(after);
            return new Outcome(!ok || after != show ? EnforceResult.NOT_ACCEPTED
                    : before == show ? EnforceResult.ALREADY_SAFE : EnforceResult.SWITCHED, did);
        } catch (Throwable t) {
            return new Outcome(EnforceResult.HAL_ERROR, did + (did.isEmpty() ? "" : ", ") + t);
        }
    }

    private static String word(boolean shown) {
        return shown ? "shown" : "covered";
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
