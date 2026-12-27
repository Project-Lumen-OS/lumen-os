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
    /** What an event of the vendor does on the screen, by its number (0: no event says it). */
    enum Action {
        NOT_OURS(0, false), RESULT(105, false), HIDE(110, false), CURTAIN(106, true), PATTERN(107, true), CORNERS(109, true), FADE(113, true),
        FADE_GONE(108, true), END(114, true), ZOOM(115, true), WHITE(116, true), DONE(118, true), DETECT(0, false);

        final int event;
        /** the vendor waits for the answer that it is done */
        final boolean acked;

        Action(int event, boolean acked) { this.event = event; this.acked = acked; }

        private static Action of(int event) {
            for (Action a : values()) if (a.event == event) return a;
            return NOT_OURS;
        }
    }

    static final String UI_MODE = "AK_Ui_Mode", UI_MODE_30W = "AK_30w_Ui_Mode", LCK = "AK_Ui_LCK_P", DETECT_END = "_Detect";
    /** Stock 108: the dismiss message comes this long after the fade's ack. */
    static final long GONE_AFTER_FADE_MS = 180;

    private AkSteps() {}

    /** The action for event {@code type} with {@code value}; {@code boards}: the family's stock draws AkBoards. */
    static Action action(int type, String value, boolean boards) {
        Action a = Action.of(type);
        if (a == Action.RESULT || a == Action.CORNERS || a == Action.HIDE) return a;        // whatever the value
        if (a == Action.NOT_OURS || a == Action.FADE_GONE && !boards) return Action.NOT_OURS;
        if (drawn(value, boards)) return a;
        return value != null && value.endsWith(DETECT_END) ? Action.DETECT : Action.NOT_OURS;
    }

    /** A value the stock screen draws for: the two UI modes, and for the board families the LCK steps. */
    static boolean drawn(String value, boolean boards) {
        return UI_MODE.equals(value) || UI_MODE_30W.equals(value) || (boards && lck(value) > 0);
    }

    /** 1 .. 4 for AK_Ui_LCK_P1 .. P4, else 0. */
    static int lck(String value) { return value != null && value.matches(LCK + "[1-4]") ? value.charAt(LCK.length()) - '0' : 0; }

    /**
     * The board a board family draws for {@code action} (stock FeatureUtils): short throw (the stock isShortFocus,
     * feature support_af_type 2, the same word as the short focus chart) 107 by value LCK1 .. LCK4 (another value keeps
     * the board on screen, stock keeps its image), 109 LCK2, 106 prepares LCK1; every other model AK4; 115 is AK4 for
     * all (stock icon_optical_zoom). {@code current}: the board on screen, null for none.
     */
    static String board(Action action, String value, boolean shortThrow, String current) {
        if (!shortThrow || action == Action.ZOOM) return AkBoards.AK4;
        if (action == Action.CORNERS) return AkBoards.LCK2;
        if (action == Action.PATTERN && lck(value) > 0) return "lck" + lck(value);
        return current != null ? current : AkBoards.LCK1;
    }

    // ------------------------------------------------------------------ the fit-to-screen hint window
    /**
     * The focusEvent 105 value of the stock fit-to-screen hint window (AK2Window.MSG_AK_UI_CURTAIN_FIT_GUIDE): with "Fit
     * to screen" on, "Fit to screen now" (newAutoKst(11)) makes the vendor reset the keystone, send 105 with it and wait
     * for newAutoKst(12). Stock SystemUI release_838 FocusUIV2 shows AuxiliaryCurtainAlignDialog for it (in the
     * HIDL and the AIDL firmwares); core CurtainAlignOverlay draws it here.
     */
    public static final String FIT_GUIDE = "AK_Curtain_Fit_Guide";
    /** Stock AuxiliaryCurtainAlignDialog lastKeyOnTime: a key up this soon after the previous one is ignored. */
    public static final long FIT_KEY_GAP_MS = 200;

    /** What a key does with the hint window: it stays; it closes with (0, false); it closes and the fit goes on with newAutoKst(12). */
    enum FitKey { STAY, CANCEL, CONTINUE }

    /** True when focusEvent ({@code type}, {@code value}) opens the fit-to-screen hint window. */
    public static boolean fitGuide(int type, String value) {
        return type == 105 && FIT_GUIDE.equals(value);
    }

    /**
     * One key up on the hint window, {@code sinceLastUpMs} after the previous key up (stock
     * AuxiliaryCurtainAlignDialog.onKeyUp): too soon is ignored; OK (DPAD_CENTER) closes the window and the fit
     * goes on, BACK closes it; any other key leaves it up.
     */
    static FitKey fitKey(boolean ok, boolean back, long sinceLastUpMs) {
        if (sinceLastUpMs <= FIT_KEY_GAP_MS) return FitKey.STAY;
        return ok ? FitKey.CONTINUE : back ? FitKey.CANCEL : FitKey.STAY;
    }
}
