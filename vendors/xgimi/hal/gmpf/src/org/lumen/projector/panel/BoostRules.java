// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/**
 * Z9X HB: when Boost (lens display mode 1, DISPLAY 151 / 152) can be left, and what a refused 52(0) means. Plain Java
 * for the host test (core test/beta6).
 *
 * Stock evidence (G0130 V6.16.24):
 * - The vendor's own rule table (the stock pq database of the model): settings_default row 17 gives lens_mode 1
 *   to every key of picture mode 5 (Performance) and 25 (Office) ("[0-9]+-[0-9]+-(5|25)-.*" -> 1), and
 *   settings_sto_mapping row 2 / settings_field_info row 2 store lens_mode only for the OTHER picture modes
 *   ("(?!(5|25)...)"). So in Performance and Office Boost belongs to the picture mode: the vendor lib
 *   DispDispatchV4::setLensDispMode answers false with "lens_mode not support change" (live log 2026-11-10 22:17:25,
 *   hb_session/live_b5/logcat_2220.txt) and the unit stays in Boost until another picture mode is chosen; that mode
 *   brings back its own stored lens_mode.
 * - Stock newsettings never sends 51 / 52(0) there: platform/common.json "dlpLumensLevel" (brightness adjustment, the
 *   path that leaves Boost) is refused by "colorModePerformance" (toast performance_mode_not_support_dlp_level) and
 *   "colorModeOffice" (office_mode_not_support_dlp_level).
 * - Stock leaves Boost with GmDisplayManager.setLensDispMode(0) and IGNORES its return value
 *   (BrightnessRepository$setLedLight$index$2$onKeyDown$1, BrightnessDialog$exitBoostMode$1$onKeyDown$1): the read-back
 *   of 152 decides, not the boolean.
 */
public final class BoostRules {
    private BoostRules() {}

    /** Vendor picture mode wires (PictureMode PERFORMANCE / OFFICE) whose Boost is fixed by the vendor. */
    static final int PM_PERFORMANCE = 5;
    static final int PM_OFFICE = 25;

    /** True when the current picture mode holds Boost itself (Performance, Office): 52(0) is refused by the vendor. */
    public static boolean lockedByPictureMode(Integer pictureModeWire) {
        if (pictureModeWire == null) return false;
        int pm = pictureModeWire;
        return pm == PM_PERFORMANCE || pm == PM_OFFICE;
    }

    public static BoostLeave onLeavePress(Boolean boost, Integer pictureModeWire) {
        return Boolean.TRUE.equals(boost) && lockedByPictureMode(pictureModeWire) ? BoostLeave.EXPLAIN_PICTURE_MODE : BoostLeave.ARM;
    }

    /**
     * @param wantOn       the value sent to 52
     * @param ret          what 52 answered
     * @param lensAfter    152 read right after (1 = Boost, 0 = normal, -1 = unreadable)
     * @param pictureMode  667-side picture mode wire read right after, null when unknown
     */
    public static BoostOutcome judge(boolean wantOn, boolean ret, int lensAfter, Integer pictureMode) {
        int want = wantOn ? 1 : 0;
        if (lensAfter == want) return BoostOutcome.DONE;                 // the vendor did it (whatever it answered)
        if (lensAfter < 0) return ret ? BoostOutcome.DONE : BoostOutcome.FAILED;
        if (!wantOn && lockedByPictureMode(pictureMode)) return BoostOutcome.LOCKED_BY_PICTURE_MODE;
        return BoostOutcome.FAILED;
    }

    /**
     * The Boost is the user's own: the lens mode read (152) is 1 on a model whose stock has the Boost step.
     * {@code boostStep}: the model's stock has the step (support_brightness_boost 1 or 2, 0 = none). Without it the
     * vendor itself keeps lens mode 1 as the NORMAL state of most picture modes, so a read of 1 is no Boost, and the
     * stock rules that send 151(0) or refuse a row act on {@code getSupportBrightnessBoost() && isBoostMode()} only.
     */
    public static boolean userBoost(Boolean raw, boolean boostStep) {
        return boostStep && Boolean.TRUE.equals(raw);
    }

    /**
     * Colour accuracy picture mode while Boost is on (hb-t7 rule, stock lumenLevelBoost): refused only when the Boost
     * is the user's own. A Boost that belongs to Performance / Office goes away with that mode (the pq database
     * settings_sto_mapping row 2), so it must not block leaving the mode; otherwise the user is trapped there.
     */
    public static boolean blocksColorAccuracy(Boolean boost, Integer pictureModeWire, boolean boostStep) {
        return userBoost(boost, boostStep) && !lockedByPictureMode(pictureModeWire);
    }

    /** Colour space choice (stock colorAdjustmentMutexBoost): refused only under the user's own Boost. */
    public static boolean refusesColorSpace(Boolean boost, boolean boostStep) {
        return userBoost(boost, boostStep);
    }

    /** A light level step: leaves Boost first with 151(0) only under the user's own Boost; stock sends no 151 otherwise. */
    public static boolean lightStepLeavesBoost(Boolean boost, boolean boostStep) {
        return userBoost(boost, boostStep);
    }
}
