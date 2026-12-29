// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.FakeVendor;

/** Where an MT9681 projector stands and how its picture lies: the projection, the keystone with its switches, and the angles of its page. */
public final class Mt9681ProjectionRowsTest extends Mt9681Evening {
    private static final int DESK = 0, CEILING = 1, REAR_DESK = 2, REAR_CEILING = 3;
    private static final String NOT_AUTO = "setAutoReverse 0";

    private static void stands(int put) { FakeVendor.answers("getProjectorPutMode", put); }

    // ------------------------------------------------------------------ the projection
    @Test public void tableAndCeilingKeepTheSideOfTheScreen() {
        everyModelWith(FeatureId.PROJECTION_MODE, m -> {
            int[][] moves = {{DESK, DESK, CEILING}, {CEILING, DESK, CEILING}, {REAR_DESK, REAR_DESK, REAR_CEILING}, {REAR_CEILING, REAR_DESK, REAR_CEILING}};
            for (int[] v : moves) {
                for (int auto : new int[] {0, 1}) {
                    FakeVendor.answers("getAutoReverse", auto);
                    stands(v[0]);
                    done(m + v[0], choose(FeatureId.PROJECTION_MODE, "table"), NOT_AUTO, "setProjectorPutMode " + v[1]);
                    FakeVendor.answers("getAutoReverse", auto);
                    stands(v[0]);
                    boolean hangs = v[0] == CEILING || v[0] == REAR_CEILING;
                    if (!hangs) assertWithMessage(m).that(choose(FeatureId.PROJECTION_MODE, "ceiling").confirm.message).isEqualTo("ceiling_desc");
                    assertWithMessage(m).that(sent()).isEmpty();
                    Result r = hangs ? choose(FeatureId.PROJECTION_MODE, "ceiling") : yes(FeatureId.PROJECTION_MODE, "ceiling");
                    if (hangs) done(m + v[0], r, NOT_AUTO, "setProjectorPutMode " + v[2]);
                    else done(m + v[0], r, NOT_AUTO, "setProjectorPutMode " + v[2], "setPushPullScreenOnOff 0");
                    assertWithMessage(m).that(r.after.get(FeatureId.PROJECTION_MODE)).isEqualTo("ceiling");
                }
            }
        });
    }

    @Test public void theRearProjectionKeepsTheProjectorWhereItStands() {
        everyModelWith(FeatureId.PROJECTION_REAR, m -> {
            int[][] moves = {{DESK, 1, REAR_DESK}, {DESK, 0, DESK}, {REAR_DESK, 0, DESK}, {CEILING, 1, REAR_CEILING}, {REAR_CEILING, 1, REAR_CEILING}, {REAR_CEILING, 0, CEILING}};
            for (int[] v : moves) {
                stands(v[0]);
                done(m + v[0], choose(FeatureId.PROJECTION_REAR, v[1] == 1 ? "on" : "off"), "setProjectorPutMode " + v[2]);
            }
        });
    }

    @Test public void autoIsASwitchOfItsOwnThatTheVendorShowsLate() {
        on("g0111");
        stands(REAR_DESK);
        Result r = choose(FeatureId.PROJECTION_MODE, "auto");
        assertThat(r.after.get(FeatureId.PROJECTION_MODE)).isEqualTo("auto");
        done("", r, "setAutoReverse 1");
        Consumer<String> keeps = FakeVendor.effect;
        int[] late = {2};
        FakeVendor.answers("getAutoReverse", 0);
        FakeVendor.stubborn("setAutoReverse", true);
        FakeVendor.effect = call -> {
            keeps.accept(call);
            if (call.equals("getAutoReverse") && late[0]-- == 0) FakeVendor.answers("getAutoReverse", 1);
        };
        done("two old answers", choose(FeatureId.PROJECTION_MODE, "auto"), "setAutoReverse 1");
        FakeVendor.answers("getAutoReverse", 0);
        failed("not at all", choose(FeatureId.PROJECTION_MODE, "auto"), "setAutoReverse 1");
        assertThat(GeometrySequences.AUTO_READ_TRIES * GeometrySequences.AUTO_READ_GAP_MS).isAtMost(1200L);
    }

    // ------------------------------------------------------------------ the keystone
    /** Restore is the whole stock reset. After mode 6 the chip needs its normal mode back. */
    @Test public void restoreBringsTheKeystoneTheZoomAndTheShiftHome() {
        everyModelWith(FeatureId.KEYSTONE_RESTORE, m -> {
            for (int mode : new int[] {0, 1, 5, 6, 7, -1}) {
                FakeVendor.answers("getCurrentKeystoneMode", mode);
                assertWithMessage(m).that(run(FeatureId.KEYSTONE_RESTORE).kind).isEqualTo(ResultKind.DONE);
                List<String> want = new ArrayList<>(List.of("correctKeystoneReset 0", "correctKeystone 50", "zoomControl 5,10", "setTiltShiftMove 13,0"));
                if (mode == 6) want.add(1, "switchKeystoneMode 0,0");
                assertWithMessage(m + " mode " + mode).that(sent()).containsExactlyElementsIn(want).inOrder();
            }
        });
    }

    @Test public void theAutoKeystoneSaysWhetherItStarted() {
        on("g0111");
        assertThat(run(FeatureId.KEYSTONE_AK_NOW).kind).isEqualTo(ResultKind.DONE);
        assertWithMessage("no autofocus before or after it").that(sent()).containsExactly("autoKst");
        FakeVendor.answers("autoKst", 0);
        Result r = run(FeatureId.KEYSTONE_AK_NOW);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(MenuTokens.R_AK);
    }

    /** With the switch in its tree the vendor looks for the screen and asks for the hint by itself; a MIRA starts with the reset and the hint. */
    @Test public void theScreenFitStartsAsTheStockDoes() {
        everyModelWith(FeatureId.KEYSTONE_FIT_NOW, m -> {
            if (menu.implemented().contains(FeatureId.KEYSTONE_CURTAIN)) {
                FakeVendor.answers("getProjCurtainAdp", 0);
                refused(m, run(FeatureId.KEYSTONE_FIT_NOW), "fit_needs_switch");
                FakeVendor.answers("getProjCurtainAdp", 1);
                done(m, run(FeatureId.KEYSTONE_FIT_NOW), "newAutoKst 11");
            } else {
                assertWithMessage(m).that(m).isIn(List.of("g0104", "g0109", "g0110"));
                done(m, run(FeatureId.KEYSTONE_FIT_NOW), "correctKeystoneReset 0", "correctKeystone 50", "zoomControl 5,10", "setTiltShiftMove 13,0");
            }
        });
    }

    @Test public void everySwitchIsOneCallButTheSmartAutofocus() {
        Map<FeatureId, String> switches = Map.of(FeatureId.KEYSTONE_REALTIME, "setAccTriggerAK", FeatureId.KEYSTONE_ON_POWER, "savePowerOnAKFlag",
                FeatureId.KEYSTONE_CURTAIN, "setProjCurtainAdp", FeatureId.KEYSTONE_OBSTACLE, "setProjScreenAdp", FeatureId.FOCUS_SMART, "setPowerOnAFUseDistance",
                FeatureId.FOCUS_ON_POWER, "powerOnAFEnable", FeatureId.FOCUS_ON_MOVE, "setAngTriggerAF", FeatureId.POWER_ON_AC, "setPowerOnMode");
        for (String m : MODELS) {
            on(m);
            switches.forEach((f, call) -> {
                if (!menu.implemented().contains(f)) return;
                for (int on : new int[] {1, 0}) {
                    Result r = choose(f, on == 1 ? "on" : "off");
                    if (f == FeatureId.FOCUS_SMART) done(m + f, r, call + " " + on, "setAngTriggerAF " + on);
                    else done(m + f, r, call + " " + on);
                    assertWithMessage(m + f).that(r.after.on(f)).isEqualTo(on == 1);
                }
            });
            assertWithMessage(m).that(menu.implemented()).contains(FeatureId.POWER_ON_AC);
        }
    }

    /** The MIRA and the AURA 3 Max have two switches in place of the smart autofocus. No other model is asked for them. */
    @Test public void theAutofocusIsOneSwitchOrTwo() {
        for (String m : MODELS) {
            on(m);
            boolean two = List.of("g0104", "g0109", "g0110").contains(m);
            assertWithMessage(m).that(menu.implemented().contains(FeatureId.FOCUS_SMART)).isEqualTo(!two);
            FakeVendor.answers("isPowerOnAFEnabled", 1);
            FakeVendor.answers("getAngTriggerAF", 0);
            FakeVendor.asked();
            assertWithMessage(m).that(shows(FeatureId.FOCUS_ON_POWER)).isEqualTo(two ? "on" : null);
            assertWithMessage(m).that(shows(FeatureId.FOCUS_ON_MOVE)).isEqualTo(two ? "off" : null);
            if (!two) assertWithMessage(m).that(sentOf("isPowerOnAFEnabled", "getAngTriggerAF")).isEmpty();
        }
    }

    // ------------------------------------------------------------------ the angles
    private final List<MenuState> live = new ArrayList<>();

    private void page(String section) {
        ((ProjectorFeatures.Live) menu).onScreen(section, section == null ? null : live::add);
        settle();
    }

    private static void leans(float roll, float pitch) { FakeVendor.answersStruct("getMotionAttitude", Float.floatToIntBits(roll), Float.floatToIntBits(pitch)); }

    /** As the dialog of the stock: the keystone after a move waits, the sensor is held awake, and both end with the page. */
    @Test public void theAnglesAreReadOnlyWhileTheirPageIsOpen() {
        on("g0111");
        FakeVendor.answers("getAccTriggerAK", 1);
        leans(359.5f, 2.25f);
        assertThat(shows(FeatureId.KEYSTONE_ANGLE_H)).isNull();
        page(MenuSpec.PICTURE);
        assertThat(sentOf("getMotionAttitude", "setMotionACalEnable", "temporarySwitchTrigger")).isEmpty();
        page(MenuSpec.KEYSTONE);
        assertThat(FakeVendor.asked()).containsExactly("getAccTriggerAK", "temporarySwitchTrigger 2,0", "setMotionACalEnable 1", "getMotionAttitude").inOrder();
        assertThat(live).hasSize(1);
        assertThat(live.get(0).get(FeatureId.KEYSTONE_ANGLE_H)).isEqualTo("-0.5°");
        assertThat(live.get(0).get(FeatureId.KEYSTONE_ANGLE_V)).isEqualTo("2.3°");
        page(MenuSpec.KEYSTONE);
        FakeVendor.asked();
        pass(10_000);
        List<String> held = sentOf("getMotionAttitude", "setMotionACalEnable", "temporarySwitchTrigger");
        assertWithMessage("twice in a second").that(held.stream().filter("getMotionAttitude"::equals).count()).isIn(com.google.common.collect.Range.closed(18L, 21L));
        assertWithMessage("every five seconds").that(held.stream().filter("setMotionACalEnable 1"::equals).count()).isEqualTo(2);
        assertThat(held).doesNotContain("temporarySwitchTrigger 2,0");
        page(null);
        assertThat(sent()).containsExactly("setMotionACalEnable 0", "temporarySwitchTrigger 2,1").inOrder();
        int seen = live.size();
        pass(6_000);
        assertThat(FakeVendor.asked()).isEmpty();
        assertThat(live).hasSize(seen);
    }

    /** The dialog of the stock hides the horizontal angle on a projector that stands on a pan-tilt head. */
    @Test public void overAPanTiltHeadTheVerticalAngleStandsAlone() {
        for (String m : new String[] {"g0125", "g0155", "g0168"}) {
            on(m);
            assertWithMessage(m).that(menu.implemented()).contains(FeatureId.KEYSTONE_ANGLE_V);
            assertWithMessage(m).that(menu.implemented()).doesNotContain(FeatureId.KEYSTONE_ANGLE_H);
            leans(0f, 2.25f);
            live.clear();
            page(MenuSpec.KEYSTONE);
            page(null);
            assertWithMessage(m).that(live.get(0).get(FeatureId.KEYSTONE_ANGLE_V)).isEqualTo("2.3°");
        }
    }

    /** The vendor keeps one byte for the switch and for the pause, so it says off while the angles are read. The row on the same page says what the user has chosen. */
    @Test public void theSwitchOfTheKeystoneIsNotThePause() {
        on("g0111");
        FakeVendor.answers("getAccTriggerAK", 1);
        Consumer<String> keeps = FakeVendor.effect;
        FakeVendor.effect = call -> {
            keeps.accept(call);
            if (call.startsWith("temporarySwitchTrigger 2,")) FakeVendor.answers("getAccTriggerAK", call.endsWith("1") ? 1 : 0);
        };
        leans(0f, 0f);
        page(MenuSpec.KEYSTONE);
        assertThat(shows(FeatureId.KEYSTONE_REALTIME)).isEqualTo("on");
        FakeVendor.asked();
        Result r = choose(FeatureId.KEYSTONE_REALTIME, "off");
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(r.after.on(FeatureId.KEYSTONE_REALTIME)).isFalse();
        assertThat(sent()).containsAtLeast("temporarySwitchTrigger 2,1", "setAccTriggerAK 0").inOrder();
        page(null);
        assertWithMessage("the end of the page does not switch it on again").that(sentOf("temporarySwitchTrigger")).isEmpty();
        assertThat(shows(FeatureId.KEYSTONE_REALTIME)).isEqualTo("off");
    }

    @Test public void aKeystoneAfterAMoveThatIsOffStaysOff() {
        on("g0111");
        FakeVendor.answers("getAccTriggerAK", 0);
        page(MenuSpec.KEYSTONE);
        page(MenuSpec.FOCUS);
        assertThat(sent()).containsExactly("setMotionACalEnable 1", "setMotionACalEnable 0").inOrder();
    }

    @Test public void anAngleIsReadAsTheStockWritesIt() {
        on("g0111");
        float[][] raw = {{180f, 181f}, {0f, 3.14159f}, {-0.04f, 270f}};
        String[][] shown = {{"180.0°", "-179.0°"}, {"0.0°", "3.1°"}, {"-0.0°", "-90.0°"}};
        for (int i = 0; i < raw.length; i++) {
            leans(raw[i][0], raw[i][1]);
            live.clear();
            page(MenuSpec.KEYSTONE);
            page(null);
            assertThat(live.get(0).get(FeatureId.KEYSTONE_ANGLE_H)).isEqualTo(shown[i][0]);
            assertThat(live.get(0).get(FeatureId.KEYSTONE_ANGLE_V)).isEqualTo(shown[i][1]);
        }
        FakeVendor.answers("getMotionAttitude", 0, 0);
        live.clear();
        page(MenuSpec.KEYSTONE);
        assertWithMessage("no reading is no angle").that(live).isEmpty();
        assertThat(choose(FeatureId.KEYSTONE_ANGLE_H, "1").kind).isEqualTo(ResultKind.REFUSED);
    }
}
