// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The steps of the auto keystone, from the event of the vendor to what is on screen, and the answer that the vendor waits for. */
public final class AkStepsTest {
    /** The acks a run of events gets: each acking step once, its own type (AkScreen sends uiAkDisplay(type)). */
    static List<Integer> acks(boolean boards, Object... ev) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < ev.length; i += 2) {
            int type = (Integer) ev[i];
            if (AkSteps.acks(AkSteps.action(type, (String) ev[i + 1], boards))) out.add(type);
        }
        return out;
    }

    private static final String UI = AkSteps.UI_MODE;

    /** On the MT9681 family. */
    @Test void everyStepOfTheStockShowsItsBoard() {
        assertWithMessage("106 curtain").that(AkSteps.action(106, UI, true)).isEqualTo(AkSteps.CURTAIN);
        assertWithMessage("107 pattern").that(AkSteps.action(107, UI, true)).isEqualTo(AkSteps.PATTERN);
        assertWithMessage("107 30w value").that(AkSteps.action(107, AkSteps.UI_MODE_30W, true)).isEqualTo(AkSteps.PATTERN);
        assertWithMessage("107 LCK P3").that(AkSteps.action(107, "AK_Ui_LCK_P3", true)).isEqualTo(AkSteps.PATTERN);
        assertWithMessage("108 fade then gone").that(AkSteps.action(108, UI, true)).isEqualTo(AkSteps.FADE_GONE);
        assertWithMessage("109 corners, any value").that(AkSteps.action(109, "86-180,1800-52,11-1016,1899-1034", true)).isEqualTo(AkSteps.CORNERS);
        assertWithMessage("110 hide, any value").that(AkSteps.action(110, null, true)).isEqualTo(AkSteps.HIDE);
        assertWithMessage("113 fade").that(AkSteps.action(113, UI, true)).isEqualTo(AkSteps.FADE);
        assertWithMessage("114 end").that(AkSteps.action(114, UI, true)).isEqualTo(AkSteps.END);
        assertWithMessage("115 zoom").that(AkSteps.action(115, UI, true)).isEqualTo(AkSteps.ZOOM);
        assertWithMessage("116 white").that(AkSteps.action(116, UI, true)).isEqualTo(AkSteps.WHITE);
        assertWithMessage("116 report json is not a step").that(AkSteps.action(116, "{\"actual_result\":1}", true)).isEqualTo(AkSteps.NOT_OURS);
        assertWithMessage("118 done").that(AkSteps.action(118, UI, true)).isEqualTo(AkSteps.DONE);
        assertWithMessage("118 tof stage end is a status").that(AkSteps.action(118, "AK_Tof_Stage_End", true)).isEqualTo(AkSteps.NOT_OURS);
        assertWithMessage("107 detect: no board, no ack").that(AkSteps.action(107, "AK_Ui_Mode_Detect", true)).isEqualTo(AkSteps.DETECT);
        assertWithMessage("105 result").that(AkSteps.action(105, "AK_Success", true)).isEqualTo(AkSteps.RESULT);
        for (int t : new int[] {104, 111, 112, 117, 119, 120, 121, 122, 333, 11001}) {
            assertWithMessage(t + " not ours").that(AkSteps.action(t, UI, true)).isEqualTo(AkSteps.NOT_OURS);
        }
        assertWithMessage("107 unknown value").that(AkSteps.action(107, "AK_Tilt_Shift_Ui_Mode", true)).isEqualTo(AkSteps.NOT_OURS);
        assertWithMessage("107 null value").that(AkSteps.action(107, null, true)).isEqualTo(AkSteps.NOT_OURS);
    }

    @Test void theFeatureListOfTheUnitNamesThePattern() {
        assertWithMessage("feature keys")
                .that(AkSteps.KEY_ADAPTIVE_AK + "|" + AkSteps.KEY_AK4_IMAGE)
                .isEqualTo("support_Adaptived_AK|obstacle_ak_image_type");
        assertWithMessage("RS 20 (5, no type): the board, ak4_bg").that(AkSteps.stockBoards("5", null)).isTrue();
        assertWithMessage("type 0: the board, ak4_bg").that(AkSteps.stockBoards("5", "0")).isTrue();
        assertWithMessage("adaptive 4: the board").that(AkSteps.stockBoards("4", null)).isTrue();
        assertWithMessage("Z9X G0082 (5, 1): the lattice, ak4_30w").that(AkSteps.stockBoards("5", "1")).isFalse();
        assertWithMessage("Z9X HB G0130 (5, 2): the lattice, ak4_30w_one_key is not measured").that(AkSteps.stockBoards("5", "2")).isFalse();
        assertWithMessage("adaptive 3: no supportAk4, the lattice").that(AkSteps.stockBoards("3", null)).isFalse();
        assertWithMessage("no feature list: the lattice (stock default 3)").that(AkSteps.stockBoards(null, null)).isFalse();
        assertWithMessage("adaptive 0: the lattice").that(AkSteps.stockBoards("0", "0")).isFalse();
        assertWithMessage("values are trimmed").that(AkSteps.stockBoards(" 5 ", " 1 ")).isFalse();
    }

    /** The older projectors draw a lattice. */
    @Test void theLatticeHasNoBoardSteps() {
        assertWithMessage("lattice 108 not ours").that(AkSteps.action(108, UI, false)).isEqualTo(AkSteps.NOT_OURS);
        assertWithMessage("lattice LCK not drawn").that(AkSteps.action(107, "AK_Ui_LCK_P1", false)).isEqualTo(AkSteps.NOT_OURS);
        assertWithMessage("lattice 107").that(AkSteps.action(107, UI, false)).isEqualTo(AkSteps.PATTERN);
        assertWithMessage("lattice 109").that(AkSteps.action(109, "x", false)).isEqualTo(AkSteps.CORNERS);
    }

    @Test void whichStepsTheVendorWaitsFor() {
        for (int act = AkSteps.NOT_OURS; act <= AkSteps.DETECT; act++) {
            boolean want = act == AkSteps.CURTAIN || act == AkSteps.PATTERN || act == AkSteps.CORNERS || act == AkSteps.FADE
                    || act == AkSteps.FADE_GONE || act == AkSteps.END || act == AkSteps.ZOOM || act == AkSteps.WHITE
                    || act == AkSteps.DONE;
            assertWithMessage("acks(" + act + ")").that(AkSteps.acks(act)).isEqualTo(want);
        }
    }

    @Test void theValuesOfTheShortThrowPattern() {
        for (int n = 1; n <= 4; n++) assertWithMessage("lck P" + n).that(AkSteps.lck("AK_Ui_LCK_P" + n)).isEqualTo(n);
        for (String v : new String[] {"AK_Ui_LCK_P0", "AK_Ui_LCK_P5", "AK_Ui_LCK_P12", "AK_Ui_LCK_", null, UI}) {
            assertWithMessage("lck " + v).that(AkSteps.lck(v)).isEqualTo(0);
        }
    }

    /** It waits about five seconds for each. */
    @Test void eachStepOfARunIsAnsweredOnce() {
        assertWithMessage("four-marker run acks")
                .that(acks(true, 106, UI, 107, UI, 109, "1-2,3-4,5-6,7-8", 113, UI, 116, UI, 118, UI, 114, UI))
                .isEqualTo(List.of(106, 107, 109, 113, 116, 118, 114));
        assertWithMessage("run with 108, 110 and a report")
                .that(acks(true, 106, UI, 107, UI, 115, UI, 109, "c", 116, "{}", 108, UI, 110, UI, 105, "AK_Success"))
                .isEqualTo(List.of(106, 107, 115, 109, 108));
        assertWithMessage("short-throw run acks")
                .that(acks(true, 106, UI, 107, "AK_Ui_LCK_P1", 107, "AK_Ui_LCK_P2", 107, "AK_Ui_LCK_P3", 107, "AK_Ui_LCK_P4",
                        109, "c", 114, UI)).isEqualTo(List.of(106, 107, 107, 107, 107, 109, 114));
        assertWithMessage("lattice run: 108 and LCK unanswered as before")
                .that(acks(false, 106, UI, 107, "AK_Ui_LCK_P2", 107, UI, 108, UI, 113, UI))
                .isEqualTo(List.of(106, 107, 113));
    }

    /** The short throw projectors have four of their own. */
    @Test void eachStepNamesItsBoard() {
        for (int act : new int[] {AkSteps.CURTAIN, AkSteps.PATTERN, AkSteps.CORNERS, AkSteps.ZOOM}) {
            assertWithMessage("four-marker board " + act).that(AkSteps.board(act, "AK_Ui_LCK_P2", false, null)).isEqualTo(AkBoards.AK4);
        }
        assertWithMessage("short 106 prepares LCK1").that(AkSteps.board(AkSteps.CURTAIN, UI, true, null)).isEqualTo(AkBoards.LCK1);
        assertWithMessage("short 107 P1").that(AkSteps.board(AkSteps.PATTERN, "AK_Ui_LCK_P1", true, null)).isEqualTo(AkBoards.LCK1);
        assertWithMessage("short 107 P4").that(AkSteps.board(AkSteps.PATTERN, "AK_Ui_LCK_P4", true, AkBoards.LCK3)).isEqualTo(AkBoards.LCK4);
        assertWithMessage("short 107 other value keeps the board").that(AkSteps.board(AkSteps.PATTERN, UI, true, AkBoards.LCK3)).isEqualTo(AkBoards.LCK3);
        assertWithMessage("short 107 other value, none yet").that(AkSteps.board(AkSteps.PATTERN, UI, true, null)).isEqualTo(AkBoards.LCK1);
        assertWithMessage("short 109 is LCK2").that(AkSteps.board(AkSteps.CORNERS, "c", true, AkBoards.LCK4)).isEqualTo(AkBoards.LCK2);
        assertWithMessage("short 115 is the four-marker board").that(AkSteps.board(AkSteps.ZOOM, UI, true, AkBoards.LCK2)).isEqualTo(AkBoards.AK4);
        assertWithMessage("108 gone after").that(AkSteps.GONE_AFTER_FADE_MS).isEqualTo(180L);
    }

    /** And its keys, which count only a moment after the last one. */
    @Test void theHintOfFitToScreen() {
        assertWithMessage("fit guide value").that(AkSteps.FIT_GUIDE).isEqualTo("AK_Curtain_Fit_Guide");
        assertWithMessage("105 fit guide opens the window").that(AkSteps.fitGuide(105, "AK_Curtain_Fit_Guide")).isTrue();
        assertWithMessage("105 result notice does not").that(AkSteps.fitGuide(105, "AK_Success")).isFalse();
        assertWithMessage("105 without a value does not").that(AkSteps.fitGuide(105, null)).isFalse();
        assertWithMessage("the guide value on 106 does not").that(AkSteps.fitGuide(106, "AK_Curtain_Fit_Guide")).isFalse();
        assertWithMessage("the guide value on 120 does not").that(AkSteps.fitGuide(120, "AK_Curtain_Fit_Guide")).isFalse();
        assertWithMessage("fit keys: three results")
                .that(List.of(AkSteps.FIT_STAY, AkSteps.FIT_CANCEL, AkSteps.FIT_CONTINUE)).containsNoDuplicates();
        assertWithMessage("OK closes and continues with newAutoKst(12)").that(AkSteps.fitKey(true, false, 5_000)).isEqualTo(AkSteps.FIT_CONTINUE);
        assertWithMessage("BACK closes only").that(AkSteps.fitKey(false, true, 5_000)).isEqualTo(AkSteps.FIT_CANCEL);
        assertWithMessage("another key keeps the window").that(AkSteps.fitKey(false, false, 5_000)).isEqualTo(AkSteps.FIT_STAY);
        assertWithMessage("OK 200 ms after the last key up is ignored").that(AkSteps.fitKey(true, false, 200)).isEqualTo(AkSteps.FIT_STAY);
        assertWithMessage("BACK 200 ms after the last key up is ignored").that(AkSteps.fitKey(false, true, 200)).isEqualTo(AkSteps.FIT_STAY);
        assertWithMessage("OK 201 ms after the last key up counts").that(AkSteps.fitKey(true, false, 201)).isEqualTo(AkSteps.FIT_CONTINUE);
        assertWithMessage("BACK 201 ms after the last key up counts").that(AkSteps.fitKey(false, true, 201)).isEqualTo(AkSteps.FIT_CANCEL);
    }
}
