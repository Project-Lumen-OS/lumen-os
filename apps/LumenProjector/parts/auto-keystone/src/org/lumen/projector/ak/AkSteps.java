// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

/**
 * What the auto keystone screen ({@link AkScreen}) does with one vendor focus event, and which board it draws: the stock
 * screen's rules as plain Java, host tested (test/ak). Stock: SystemUI FocusUIV2.onProjectorFocusEventCall hands
 * AK2Window.show(type, value) the events whose value is a drawn mode (AK_Ui_Mode, AK_30w_Ui_Mode, AK_Ui_LCK_P1 .. P4),
 * onProjectorFocusEventAkCall every 109 (the corners) and 110 (dismiss); 105 is the result notice.
 *
 * | event | action        | stock show()                                        | ack (uiAkDisplay)          |
 * |-------|---------------|-----------------------------------------------------|----------------------------|
 * | 106   | CURTAIN       | white oval 0.1 -> 2.1, 500 ms, after 100 / 400 ms    | 106 at the end             |
 * | 107   | PATTERN       | the board full screen (LCK by value)                | 107 once it is drawn       |
 * | 108   | FADE_GONE     | board alpha 1 -> 0, 500 ms, dismiss 180 ms later    | 108 at the fade end        |
 * | 109   | CORNERS       | after 88 ms the board slides into the corners       | 109 at the end             |
 * | 110   | HIDE          | dismiss                                             | none                       |
 * | 113   | FADE          | board alpha 1 -> 0, 500 ms                          | 113 at the end             |
 * | 114   | END           | dismiss                                             | 114 at once                |
 * | 115   | ZOOM          | the board with the optical zoom caption             | 115 once it is drawn       |
 * | 116   | WHITE         | white layer alpha 0 -> 1, 300 ms                    | 116 at the end             |
 * | 118   | DONE          | the done animation                                  | 118 at its start           |
 * A drawn step with a value we have no board for (the _Detect environment monitor) is DETECT: the screen goes, no ack.
 * 108 and the LCK values are steps of the board families' stock only ({@code boards}); for the lattice families they
 * stay NOT_OURS as before.
 */
public final class AkSteps {
    static final int NOT_OURS = 0, RESULT = 1, HIDE = 2, CURTAIN = 3, PATTERN = 4, CORNERS = 5, FADE = 6, FADE_GONE = 7,
            END = 8, ZOOM = 9, WHITE = 10, DONE = 11, DETECT = 12;
    static final String UI_MODE = "AK_Ui_Mode", UI_MODE_30W = "AK_30w_Ui_Mode", LCK = "AK_Ui_LCK_P", DETECT_END = "_Detect";
    /** Stock 108: the dismiss message comes this long after the fade's ack. */
    static final long GONE_AFTER_FADE_MS = 180;

    private AkSteps() {}

    /** The action for event {@code type} with {@code value}; {@code boards}: the family's stock draws AkBoards. */
    static int action(int type, String value, boolean boards) {
        switch (type) {
            case 105: return RESULT;
            case 109: return CORNERS;
            case 110: return HIDE;
            case 108:
                if (!boards) return NOT_OURS;
                // fall through: a drawn step of the board families
            case 106: case 107: case 113: case 114: case 115: case 116: case 118:
                if (!drawn(value, boards)) return value != null && value.endsWith(DETECT_END) ? DETECT : NOT_OURS;
                return step(type);
            default:
                return NOT_OURS;
        }
    }

    private static int step(int type) {
        switch (type) {
            case 106: return CURTAIN;
            case 107: return PATTERN;
            case 108: return FADE_GONE;
            case 113: return FADE;
            case 114: return END;
            case 115: return ZOOM;
            case 116: return WHITE;
            default: return DONE;
        }
    }

    /** A value the stock screen draws for: the two UI modes, and for the board families the LCK steps. */
    static boolean drawn(String value, boolean boards) {
        return UI_MODE.equals(value) || UI_MODE_30W.equals(value) || (boards && lck(value) > 0);
    }

    /** 1 .. 4 for AK_Ui_LCK_P1 .. P4, else 0. */
    static int lck(String value) {
        if (value == null || value.length() != LCK.length() + 1 || !value.startsWith(LCK)) return 0;
        int n = value.charAt(LCK.length()) - '0';
        return n >= 1 && n <= 4 ? n : 0;
    }

    /** The action acks the vendor (every drawn step and the corners; never the result, a hide or DETECT). */
    static boolean acks(int action) {
        return action >= CURTAIN && action <= DONE;
    }

    /** The stock feature keys of the pattern choice (SystemUI FeatureUtils SUPPORT_ADAPTIVED_AK, FEATURE_AK4_IMAGE_TYPE). */
    static final String KEY_ADAPTIVE_AK = "support_Adaptived_AK", KEY_AK4_IMAGE = "obstacle_ak_image_type";

    /**
     * The HalController families (Z9X, RS 20, Z9X HB): true when the unit's stock draws the board ({@link AkBoards#AK4}),
     * false for the config.yaml lattice. Stock SystemUI release_838 of these firmwares (FeatureUtils static init,
     * AK2Window.show 107 / 109, the same code on the Z9X, the RS 20 v1.6.52 and the Z9X HB): supportAk4 = the adaptive AK
     * value (default "3") compares as a string to "4" or more (FeatureSupportUtils.A_AUTO_FOCUS_UI); then the AK4 image
     * type (default "0"): "1" = ak4_30w, the config.yaml lattice (Z9X G0082: 5, 1), any other = ak4_bg, the board (RS 20
     * G0063 .. G0089: 5 and no type; its vendor reference picture public/AK/2.png is the MT9681 one the board was
     * measured on). "2" is the Z9X HB's ak4_30w_one_key (G0130: 5, 2) and no supportAk4 is ak2_two_bg: neither is
     * measured, they keep the lattice. {@code adaptive} / {@code type}: the feature values, null when absent.
     */
    static boolean stockBoards(String adaptive, String type) {
        String a = adaptive != null ? adaptive.trim() : "3";
        String t = type != null ? type.trim() : "0";
        return a.compareTo("4") >= 0 && !"1".equals(t) && !"2".equals(t);
    }

    /**
     * The board a board family draws for {@code action} (stock FeatureUtils): short throw (the stock isShortFocus,
     * feature support_af_type 2, the same word as the short focus chart) 107 by value LCK1 .. LCK4 (another value keeps
     * the board on screen, stock keeps its image), 109 LCK2, 106 prepares LCK1; every other model AK4; 115 is AK4 for
     * all (stock icon_optical_zoom). {@code current}: the board on screen, null for none.
     */
    static String board(int action, String value, boolean shortThrow, String current) {
        if (!shortThrow || action == ZOOM) return AkBoards.AK4;
        if (action == CORNERS) return AkBoards.LCK2;
        if (action == PATTERN) {
            int n = lck(value);
            if (n > 0) return "lck" + n;
            return current != null ? current : AkBoards.LCK1;
        }
        return current != null ? current : AkBoards.LCK1;
    }

    // ------------------------------------------------------------------ the fit-to-screen hint window
    /**
     * The focusEvent 105 value of the stock fit-to-screen hint window (AK2Window.MSG_AK_UI_CURTAIN_FIT_GUIDE): with "Fit
     * to screen" on, "Fit to screen now" (newAutoKst(11)) makes the vendor reset the keystone, send 105 with it and wait
     * for newAutoKst(12). Stock SystemUI release_838 FocusUIV2 shows AuxiliaryCurtainAlignDialog for it (:552 in the
     * HIDL firmwares, :584-588 in the AIDL ones); core CurtainAlignOverlay draws it here.
     */
    public static final String FIT_GUIDE = "AK_Curtain_Fit_Guide";
    /** Stock AuxiliaryCurtainAlignDialog lastKeyOnTime: a key up this soon after the previous one is ignored. */
    public static final long FIT_KEY_GAP_MS = 200;
    /** {@link #fitKey}: the window stays; it closes with (0, false); it closes and the fit goes on with newAutoKst(12). */
    public static final int FIT_STAY = 0, FIT_CANCEL = 1, FIT_CONTINUE = 2;

    /** True when focusEvent ({@code type}, {@code value}) opens the fit-to-screen hint window. */
    public static boolean fitGuide(int type, String value) {
        return type == 105 && FIT_GUIDE.equals(value);
    }

    /**
     * One key up on the hint window, {@code sinceLastUpMs} after the previous key up (stock
     * AuxiliaryCurtainAlignDialog.onKeyUp :221-233): too soon is ignored; OK (DPAD_CENTER) closes the window and the fit
     * goes on, BACK closes it; any other key leaves it up.
     */
    public static int fitKey(boolean ok, boolean back, long sinceLastUpMs) {
        if (sinceLastUpMs <= FIT_KEY_GAP_MS) return FIT_STAY;
        if (ok) return FIT_CONTINUE;
        return back ? FIT_CANCEL : FIT_STAY;
    }
}
