// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import java.util.ArrayList;
import java.util.List;

/**
 * Host check of the auto keystone screen's event rules ({@link AkSteps}) against the stock screen (SystemUI release_838
 * FocusUIV2 + AK2Window of the MT9681 firmwares, jadx; the lattice families keep their rules), and of the boards
 * ({@link AkBoards}) against the measured stock drawables. sh test/ak/run.sh
 */
public final class AkStepsTest {
    private static int failed, passed;

    static void eq(String what, Object want, Object got) {
        if (want == got || (want != null && want.equals(got))) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    /** The acks a run of events gets: each acking step once, its own type (AkScreen sends uiAkDisplay(type)). */
    static List<Integer> acks(boolean boards, Object... ev) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < ev.length; i += 2) {
            int type = (Integer) ev[i];
            if (AkSteps.acks(AkSteps.action(type, (String) ev[i + 1], boards))) out.add(type);
        }
        return out;
    }

    public static void main(String[] a) {
        String ui = AkSteps.UI_MODE;
        // ---- the board families (MT9681): every stock show() step
        eq("106 curtain", AkSteps.CURTAIN, AkSteps.action(106, ui, true));
        eq("107 pattern", AkSteps.PATTERN, AkSteps.action(107, ui, true));
        eq("107 30w value", AkSteps.PATTERN, AkSteps.action(107, AkSteps.UI_MODE_30W, true));
        eq("107 LCK P3", AkSteps.PATTERN, AkSteps.action(107, "AK_Ui_LCK_P3", true));
        eq("108 fade then gone", AkSteps.FADE_GONE, AkSteps.action(108, ui, true));
        eq("109 corners, any value", AkSteps.CORNERS, AkSteps.action(109, "86-180,1800-52,11-1016,1899-1034", true));
        eq("110 hide, any value", AkSteps.HIDE, AkSteps.action(110, null, true));
        eq("113 fade", AkSteps.FADE, AkSteps.action(113, ui, true));
        eq("114 end", AkSteps.END, AkSteps.action(114, ui, true));
        eq("115 zoom", AkSteps.ZOOM, AkSteps.action(115, ui, true));
        eq("116 white", AkSteps.WHITE, AkSteps.action(116, ui, true));
        eq("116 report json is not a step", AkSteps.NOT_OURS, AkSteps.action(116, "{\"actual_result\":1}", true));
        eq("118 done", AkSteps.DONE, AkSteps.action(118, ui, true));
        eq("118 tof stage end is a status", AkSteps.NOT_OURS, AkSteps.action(118, "AK_Tof_Stage_End", true));
        eq("107 detect: no board, no ack", AkSteps.DETECT, AkSteps.action(107, "AK_Ui_Mode_Detect", true));
        eq("105 result", AkSteps.RESULT, AkSteps.action(105, "AK_Success", true));
        for (int t : new int[] {104, 111, 112, 117, 119, 120, 121, 122, 333, 11001}) {
            eq(t + " not ours", AkSteps.NOT_OURS, AkSteps.action(t, ui, true));
        }
        eq("107 unknown value", AkSteps.NOT_OURS, AkSteps.action(107, "AK_Tilt_Shift_Ui_Mode", true));
        eq("107 null value", AkSteps.NOT_OURS, AkSteps.action(107, null, true));
        // ---- the pattern of the HalController families from the unit's feature list (stock SystemUI release_838
        // FeatureUtils + AK2Window.show: supportAk4 = adaptive >= "4" as strings, then the AK4 image type)
        eq("feature keys", "support_Adaptived_AK|obstacle_ak_image_type", AkSteps.KEY_ADAPTIVE_AK + "|" + AkSteps.KEY_AK4_IMAGE);
        eq("RS 20 (5, no type): the board, ak4_bg", true, AkSteps.stockBoards("5", null));
        eq("type 0: the board, ak4_bg", true, AkSteps.stockBoards("5", "0"));
        eq("adaptive 4: the board", true, AkSteps.stockBoards("4", null));
        eq("Z9X G0082 (5, 1): the lattice, ak4_30w", false, AkSteps.stockBoards("5", "1"));
        eq("Z9X HB G0130 (5, 2): the lattice, ak4_30w_one_key is not measured", false, AkSteps.stockBoards("5", "2"));
        eq("adaptive 3: no supportAk4, the lattice", false, AkSteps.stockBoards("3", null));
        eq("no feature list: the lattice (stock default 3)", false, AkSteps.stockBoards(null, null));
        eq("adaptive 0: the lattice", false, AkSteps.stockBoards("0", "0"));
        eq("values are trimmed", false, AkSteps.stockBoards(" 5 ", " 1 "));
        // ---- the lattice families (HalController) keep their rules: no 108, no LCK values
        eq("lattice 108 not ours", AkSteps.NOT_OURS, AkSteps.action(108, ui, false));
        eq("lattice LCK not drawn", AkSteps.NOT_OURS, AkSteps.action(107, "AK_Ui_LCK_P1", false));
        eq("lattice 107", AkSteps.PATTERN, AkSteps.action(107, ui, false));
        eq("lattice 109", AkSteps.CORNERS, AkSteps.action(109, "x", false));
        // ---- which actions ack
        for (int act = AkSteps.NOT_OURS; act <= AkSteps.DETECT; act++) {
            boolean want = act == AkSteps.CURTAIN || act == AkSteps.PATTERN || act == AkSteps.CORNERS || act == AkSteps.FADE
                    || act == AkSteps.FADE_GONE || act == AkSteps.END || act == AkSteps.ZOOM || act == AkSteps.WHITE
                    || act == AkSteps.DONE;
            eq("acks(" + act + ")", want, AkSteps.acks(act));
        }
        // ---- LCK values
        for (int n = 1; n <= 4; n++) eq("lck P" + n, n, AkSteps.lck("AK_Ui_LCK_P" + n));
        for (String v : new String[] {"AK_Ui_LCK_P0", "AK_Ui_LCK_P5", "AK_Ui_LCK_P12", "AK_Ui_LCK_", null, ui}) {
            eq("lck " + v, 0, AkSteps.lck(v));
        }
        // ---- one stock run each, the acks in order and each once (the vendor waits for every one, about 5 s each)
        eq("four-marker run acks", List.of(106, 107, 109, 113, 116, 118, 114),
                acks(true, 106, ui, 107, ui, 109, "1-2,3-4,5-6,7-8", 113, ui, 116, ui, 118, ui, 114, ui));
        eq("run with 108, 110 and a report", List.of(106, 107, 115, 109, 108),
                acks(true, 106, ui, 107, ui, 115, ui, 109, "c", 116, "{}", 108, ui, 110, ui, 105, "AK_Success"));
        eq("short-throw run acks", List.of(106, 107, 107, 107, 107, 109, 114),
                acks(true, 106, ui, 107, "AK_Ui_LCK_P1", 107, "AK_Ui_LCK_P2", 107, "AK_Ui_LCK_P3", 107, "AK_Ui_LCK_P4",
                        109, "c", 114, ui));
        eq("lattice run: 108 and LCK unanswered as before", List.of(106, 107, 113),
                acks(false, 106, ui, 107, "AK_Ui_LCK_P2", 107, ui, 108, ui, 113, ui));
        // ---- boards (stock FeatureUtils: short throw LCK, everyone else ak4_bg; 115 icon_optical_zoom)
        for (int act : new int[] {AkSteps.CURTAIN, AkSteps.PATTERN, AkSteps.CORNERS, AkSteps.ZOOM}) {
            eq("four-marker board " + act, AkBoards.AK4, AkSteps.board(act, "AK_Ui_LCK_P2", false, null));
        }
        eq("short 106 prepares LCK1", AkBoards.LCK1, AkSteps.board(AkSteps.CURTAIN, ui, true, null));
        eq("short 107 P1", AkBoards.LCK1, AkSteps.board(AkSteps.PATTERN, "AK_Ui_LCK_P1", true, null));
        eq("short 107 P4", AkBoards.LCK4, AkSteps.board(AkSteps.PATTERN, "AK_Ui_LCK_P4", true, AkBoards.LCK3));
        eq("short 107 other value keeps the board", AkBoards.LCK3, AkSteps.board(AkSteps.PATTERN, ui, true, AkBoards.LCK3));
        eq("short 107 other value, none yet", AkBoards.LCK1, AkSteps.board(AkSteps.PATTERN, ui, true, null));
        eq("short 109 is LCK2", AkBoards.LCK2, AkSteps.board(AkSteps.CORNERS, "c", true, AkBoards.LCK4));
        eq("short 115 is the four-marker board", AkBoards.AK4, AkSteps.board(AkSteps.ZOOM, ui, true, AkBoards.LCK2));
        eq("108 gone after", 180L, AkSteps.GONE_AFTER_FADE_MS);

        // ---- the fit-to-screen hint window (stock FocusUIV2 105 + AuxiliaryCurtainAlignDialog.onKeyUp :221-233)
        eq("fit guide value", "AK_Curtain_Fit_Guide", AkSteps.FIT_GUIDE);
        eq("105 fit guide opens the window", true, AkSteps.fitGuide(105, "AK_Curtain_Fit_Guide"));
        eq("105 result notice does not", false, AkSteps.fitGuide(105, "AK_Success"));
        eq("105 without a value does not", false, AkSteps.fitGuide(105, null));
        eq("the guide value on 106 does not", false, AkSteps.fitGuide(106, "AK_Curtain_Fit_Guide"));
        eq("the guide value on 120 does not", false, AkSteps.fitGuide(120, "AK_Curtain_Fit_Guide"));
        eq("fit keys: three results", 3, new java.util.HashSet<>(List.of(AkSteps.FIT_STAY, AkSteps.FIT_CANCEL,
                AkSteps.FIT_CONTINUE)).size());
        eq("OK closes and continues with newAutoKst(12)", AkSteps.FIT_CONTINUE, AkSteps.fitKey(true, false, 5_000));
        eq("BACK closes only", AkSteps.FIT_CANCEL, AkSteps.fitKey(false, true, 5_000));
        eq("another key keeps the window", AkSteps.FIT_STAY, AkSteps.fitKey(false, false, 5_000));
        eq("OK 200 ms after the last key up is ignored", AkSteps.FIT_STAY, AkSteps.fitKey(true, false, 200));
        eq("BACK 200 ms after the last key up is ignored", AkSteps.FIT_STAY, AkSteps.fitKey(false, true, 200));
        eq("OK 201 ms after the last key up counts", AkSteps.FIT_CONTINUE, AkSteps.fitKey(true, false, 201));
        eq("BACK 201 ms after the last key up counts", AkSteps.FIT_CANCEL, AkSteps.fitKey(false, true, 201));

        int[] b = AkBoardsTest.run();
        passed += b[0];
        failed += b[1];
        System.out.println("AkStepsTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
