// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The fail-safe action itself (pure, host-tested with a fake HAL). Nothing here writes a vendor setting.
 *
 * Vendor modes (DisplayManager 127 getHumanDetectMode, stock SystemUI and settings): 0 = EYE_PROTECT_DEFAULT_MODE, "eye follow": the picture keeps running and nativeui
 * draws a black silhouette over the person; 1 = EYE_PROTECT_SAFE_MODE, "be at ease": the vendor covers the whole
 * picture itself (no drawer needed). The mode is the user's choice and the vendor keeps it outside /data (Env key
 * hd_cutout_mask_mod, written by 126 setHumanDetectMode), so this app only READS it:
 * with the drawer down, mode 1 needs nothing ({@link EnforceResult#ALREADY_SAFE}), any other value is eye follow without a
 * mask ({@link EnforceResult#EYE_FOLLOW}) and {@link Guard} blanks the picture instead.
 *
 * Blank ({@link Action#COVER}): the picture is covered by this app's own full-screen black window ({@link Cover}): {@link Hal#coverPicture},
 * then {@link Hal#pictureShown}, which must read covered. The cover is no vendor state: it lives in this process and is
 * gone after a reboot. The mode is read for the log only.
 *
 * Restore ({@link Action#UNCOVER}): only to undo this app's own blank, once {@link Guard} has seen detection armed again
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

        /** Take this app's cover away (only {@link Action#UNCOVER}). */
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

        /** the picture is as it was asked for, or the user has chosen a mode that needs nothing */
        boolean safe() { return result == EnforceResult.ALREADY_SAFE || result == EnforceResult.SWITCHED; }

        @Override public String toString() {
            return result + " (" + detail + ")";
        }
    }

    private Enforce() {}

    /** COVER also reads the mode, for the log alone. SWITCHED = the picture was changed and reads so, ALREADY_SAFE = it was like that before. */
    static Outcome run(Hal hal, Action action) {
        if (action == Action.MODE) return mode(hal);
        if (action == Action.UNCOVER) return turn(hal, true);
        Outcome cover = turn(hal, false);
        return new Outcome(cover.result, "cover: " + cover.detail + "; mode: " + modeLog(hal));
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
