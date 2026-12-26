// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The Boost of the user, the one that a picture mode holds, and what each of them refuses. */
public final class BoostRulesTest {
    private static void gamut(String model, boolean step) {
        assertWithMessage(model + " gamut at lens level 0").that(BoostRules.refusesColorSpace(false, step)).isFalse();
        assertWithMessage(model + " gamut at lens level 1").that(BoostRules.refusesColorSpace(true, step)).isEqualTo(step);
        assertWithMessage(model + " gamut with unknown lens level").that(BoostRules.refusesColorSpace(null, step)).isFalse();
    }

    /** Performance and Office. */
    @Test void theLensModeIsFixedInTwoPictureModes() {
        int[] all = {1, 4, 5, 9, 10, 11, 12, 13, 14, 15, 16, 17, 25, 26, 29};
        for (int pm : all) assertWithMessage("locked " + pm).that(BoostRules.lockedByPictureMode(pm)).isEqualTo(pm == 5 || pm == 25);
        assertWithMessage("locked null").that(BoostRules.lockedByPictureMode(null)).isFalse();
        assertWithMessage("PM_PERFORMANCE").that(BoostRules.PM_PERFORMANCE).isEqualTo(5);
        assertWithMessage("PM_OFFICE").that(BoostRules.PM_OFFICE).isEqualTo(25);
    }

    /** Performance and Office hold it: LEFT explains that there, and asks for a second press elsewhere. */
    @Test void leftOnTheBoostStepAsksOrExplains() {
        assertWithMessage("leave perf").that(BoostRules.onLeavePress(true, 5)).isEqualTo(BoostLeave.EXPLAIN_PICTURE_MODE);
        assertWithMessage("leave office").that(BoostRules.onLeavePress(true, 25)).isEqualTo(BoostLeave.EXPLAIN_PICTURE_MODE);
        assertWithMessage("leave standard").that(BoostRules.onLeavePress(true, 1)).isEqualTo(BoostLeave.ARM);
        assertWithMessage("leave ai").that(BoostRules.onLeavePress(true, 12)).isEqualTo(BoostLeave.ARM);
        assertWithMessage("leave unknown pm").that(BoostRules.onLeavePress(true, null)).isEqualTo(BoostLeave.ARM);
        assertWithMessage("leave no boost").that(BoostRules.onLeavePress(false, 5)).isEqualTo(BoostLeave.ARM);
        assertWithMessage("leave boost unknown").that(BoostRules.onLeavePress(null, 5)).isEqualTo(BoostLeave.ARM);
    }

    /** Not what it answers to the call. */
    @Test void whatTheVendorReadsBackDecides() {
        assertWithMessage("off ok").that(BoostRules.judge(false, true, 0, 1)).isEqualTo(BoostOutcome.DONE);
        assertWithMessage("off false but done").that(BoostRules.judge(false, false, 0, 1)).isEqualTo(BoostOutcome.DONE);
        assertWithMessage("off refused perf (live 22:17:25)").that(BoostRules.judge(false, false, 1, 5)).isEqualTo(BoostOutcome.LOCKED_BY_PICTURE_MODE);
        assertWithMessage("off refused office").that(BoostRules.judge(false, false, 1, 25)).isEqualTo(BoostOutcome.LOCKED_BY_PICTURE_MODE);
        assertWithMessage("off refused standard").that(BoostRules.judge(false, false, 1, 1)).isEqualTo(BoostOutcome.FAILED);
        assertWithMessage("off true but still on").that(BoostRules.judge(false, true, 1, 1)).isEqualTo(BoostOutcome.FAILED);
        assertWithMessage("off unreadable true").that(BoostRules.judge(false, true, -1, 1)).isEqualTo(BoostOutcome.DONE);
        assertWithMessage("off unreadable false").that(BoostRules.judge(false, false, -1, 5)).isEqualTo(BoostOutcome.FAILED);
        assertWithMessage("on ok").that(BoostRules.judge(true, true, 1, 1)).isEqualTo(BoostOutcome.DONE);
        assertWithMessage("on false but done").that(BoostRules.judge(true, false, 1, 1)).isEqualTo(BoostOutcome.DONE);
        assertWithMessage("on refused").that(BoostRules.judge(true, false, 0, 1)).isEqualTo(BoostOutcome.FAILED);
        assertWithMessage("on true but still off").that(BoostRules.judge(true, true, 0, 1)).isEqualTo(BoostOutcome.FAILED);
        assertWithMessage("on refused perf pm").that(BoostRules.judge(true, false, 0, 5)).isEqualTo(BoostOutcome.FAILED);
    }

    /** The one that Performance or Office holds goes with the picture mode. */
    @Test void theBoostOfTheUserBlocksColourAccuracy() {
        assertWithMessage("ca user boost").that(BoostRules.blocksColorAccuracy(true, 1, true)).isTrue();
        assertWithMessage("ca perf boost").that(BoostRules.blocksColorAccuracy(true, 5, true)).isFalse();
        assertWithMessage("ca office boost").that(BoostRules.blocksColorAccuracy(true, 25, true)).isFalse();
        assertWithMessage("ca no boost").that(BoostRules.blocksColorAccuracy(false, 1, true)).isFalse();
        assertWithMessage("ca unknown").that(BoostRules.blocksColorAccuracy(null, 1, true)).isFalse();
        assertWithMessage("ca boost pm unknown").that(BoostRules.blocksColorAccuracy(true, null, true)).isTrue();
    }

    /** Support_brightness_boost of the feature list: some models of the line have the step, some have not. */
    @Test void theStepComesFromTheFeatureListOfTheModel() {
        String[] names = {"G0130", "G0118 V6.16", "G0148", "G0118 V6.17", "G0147", "step 1"};
        boolean[] step = {true, true, false, false, false, true};
        for (int i = 0; i < names.length; i++) {
            boolean s = step[i];
            for (Boolean raw : new Boolean[]{true, false, null}) {
                boolean own = step[i] && Boolean.TRUE.equals(raw);
                assertWithMessage(names[i] + " user boost " + raw).that(BoostRules.userBoost(raw, s)).isEqualTo(own);
                assertWithMessage(names[i] + " light step 151(0) " + raw).that(BoostRules.lightStepLeavesBoost(raw, s)).isEqualTo(own);
                assertWithMessage(names[i] + " colour space " + raw).that(BoostRules.refusesColorSpace(raw, s)).isEqualTo(own);
                for (int pm : new int[]{1, 5, 12, 25}) {
                    assertWithMessage(names[i] + " colour accuracy " + raw + " pm " + pm)
                            .that(BoostRules.blocksColorAccuracy(raw, pm, s)).isEqualTo(own && pm != 5 && pm != 25);
                }
            }
        }
    }

    /** Standard with the lens mode that the vendor reads back: a Boost only where the light has a step for it. */
    @Test void theColourSpaceIsRefusedOnlyNextToAStep() {
        gamut("G0082", true);
        gamut("RS 20", true);
        gamut("G0070", false);
    }

    /** The Z6X Pro and the G0148 read lens mode 1 all the time. */
    @Test void withoutAStepNothingIsRefused() {
        assertWithMessage("colour accuracy").that(BoostRules.blocksColorAccuracy(true, 1, false)).isFalse();
        assertWithMessage("colour space").that(BoostRules.refusesColorSpace(true, false)).isFalse();
        assertWithMessage("a step of the light").that(BoostRules.lightStepLeavesBoost(true, false)).isFalse();
    }
}
