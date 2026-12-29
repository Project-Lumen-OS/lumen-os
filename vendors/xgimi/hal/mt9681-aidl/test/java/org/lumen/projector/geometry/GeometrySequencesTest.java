// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.projector.hal.HalToggle;

/**
 * The calls of the stock for the resets, the autofocus, the placement and the level angles, over a vendor that keeps what it is told. The
 * resets send the lens and the zoom home, so a call too many or too few is a motor that runs or does not. What a row shows is what the
 * vendor says after the call, never what was asked of it.
 */
public final class GeometrySequencesTest {
    private static final int NORMAL = 0;

    private final List<String> sent = new ArrayList<>();
    private int put = Placement.FRONT_DESK, keystoneMode = NORMAL;
    private boolean auto, stubborn;
    /** The vendor turns its auto flip after so many reads. */
    private int slow;
    private boolean wanted;
    private final float[] attitude = {1f, 2f};
    private final Set<HalToggle> on = EnumSet.noneOf(HalToggle.class);
    private final GeometryHal vendor = (GeometryHal) Proxy.newProxyInstance(GeometryHal.class.getClassLoader(), new Class<?>[] {GeometryHal.class}, (proxy, m, args) -> {
        switch (m.getName()) {
            case "putMode": return put;
            case "keystoneMode": return keystoneMode;
            case "attitude": return attitude;
            case "get": return on.contains(args[0]);
            case "autoReverse":
                sent.add("autoReverse");
                if (slow-- <= 0 && !stubborn) auto = wanted;
                return auto;
            default:
        }
        sent.add(m.getName() + (args == null ? "" : " " + Arrays.toString(args)));
        if (!stubborn) keeps(m.getName(), args);
        return m.getReturnType() == int.class ? (Object) GeometrySequences.AK_STARTED : m.getReturnType() == boolean.class ? true : null;
    });

    private void keeps(String call, Object[] args) {
        switch (call) {
            case "putModeSet": put = (int) args[0]; break;
            case "autoReverseOn": wanted = true; break;
            case "autoReverseOff": wanted = false; break;
            case "keystoneModeNormal": keystoneMode = NORMAL; break;
            case "set":
                if ((boolean) args[1]) on.add((HalToggle) args[0]);
                else on.remove((HalToggle) args[0]);
                break;
            default:
        }
    }

    private List<String> sent() {
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    // ------------------------------------------------------------------ the resets
    /** The key of the corners puts back the picture alone, the row of the menu sends the zoom and the lens home as well. */
    @Test
    void onlyTheWholeResetMovesTheMotors() throws Exception {
        assertThat(GeometrySequences.cornerReset(vendor)).isFalse();
        assertThat(sent()).containsExactly("keystoneReset");
        assertThat(GeometrySequences.keystoneReset(vendor)).isFalse();
        assertThat(sent()).containsExactly("keystoneReset", "keystoneLowDefault", "zoomHome", "lensShiftHome").inOrder();
        keystoneMode = GeometryHal.KEYSTONE_MODE_SWITCH_BACK;
        assertThat(GeometrySequences.cornerReset(vendor)).isTrue();
        assertThat(sent()).containsExactly("keystoneReset", "keystoneModeNormal").inOrder();
        keystoneMode = GeometryHal.KEYSTONE_MODE_SWITCH_BACK;
        assertThat(GeometrySequences.keystoneReset(vendor)).isTrue();
        assertThat(sent()).containsExactly("keystoneReset", "keystoneModeNormal", "keystoneLowDefault", "zoomHome", "lensShiftHome").inOrder();
    }

    /** The corners are written into the grid that the vendor has. In its other kinds of keystone these places of the grid are something else. */
    @Test
    void cornersAreForTheKeystoneOfFourPoints() {
        Keystone.requireFourPoint(new Keystone.Grid(Keystone.MODE_FOUR_POINT));
        assertThrows(IllegalArgumentException.class, () -> Keystone.requireFourPoint(new Keystone.Grid(Keystone.MODE_FOUR_POINT + 1)));
        assertThrows(IllegalArgumentException.class, () -> Keystone.requireFourPoint(null));
    }

    // ------------------------------------------------------------------ the autofocus and the auto keystone
    @Test
    void theAutofocusAndItsCard() throws Exception {
        GeometrySequences.autoFocus(vendor);
        assertThat(sent()).containsExactly("autoFocusKey");
        GeometrySequences.afCardOpen(vendor);
        GeometrySequences.afCardClosed(vendor);
        GeometrySequences.afStop(vendor);
        assertThat(sent()).containsExactly("focusCardStatus [4]", "focusCardStatus [5]", "focusCardStatus [3]", "focusCardStatus [3]").inOrder();
        GeometrySequences.akShown(vendor, 7);
        assertThat(sent()).containsExactly("uiAkDisplay [7]");
    }

    /** The menu tells a keystone that runs from one that did not start by the byte of the vendor. */
    @Test
    void theAnswerOfTheAutoKeystoneIsTheVendors() throws Exception {
        assertThat(GeometrySequences.autoKeystone(vendor)).isEqualTo(GeometrySequences.AK_STARTED);
        assertThat(GeometrySequences.autoKeystoneIfFree(vendor)).isEqualTo(GeometrySequences.AK_STARTED);
        assertThat(GeometrySequences.screenFitIfFree(vendor)).isEqualTo(GeometrySequences.AK_STARTED);
        assertThat(sent()).containsExactly("autoKeystone", "autoKeystone", "screenFit [" + GeometryHal.FIT_START + "]").inOrder();
    }

    // ------------------------------------------------------------------ the switches
    @Test
    void aSwitchShowsWhatTheVendorHas() throws Exception {
        for (HalToggle t : HalToggle.values()) {
            for (boolean to : new boolean[] {true, false}) {
                assertWithMessage(t + " " + to).that(GeometrySequences.toggle(vendor, t, to)).isEqualTo(to);
                List<String> calls = new ArrayList<>(List.of("set [" + t + ", " + to + "]"));
                if (t == HalToggle.SMART_AF) calls.add("set [MOVE_AF, " + to + "]");               // two halves of one row in the stock
                assertThat(sent()).containsExactlyElementsIn(calls).inOrder();
            }
        }
        stubborn = true;
        assertThat(GeometrySequences.toggle(vendor, HalToggle.MOVE_AK, true)).isFalse();
    }

    @Test
    void theAutoFlipIsReadUntilTheVendorHasTurnedIt() throws Exception {
        List<Long> pauses = new ArrayList<>();
        for (boolean to : new boolean[] {true, false}) {
            String call = to ? "autoReverseOn" : "autoReverseOff";
            assertThat(GeometrySequences.autoTurn(vendor, to, pauses::add)).isEqualTo(to);
            assertThat(sent()).containsExactly(call, "autoReverse").inOrder();
            assertThat(pauses).isEmpty();
            auto = !to;
            slow = 3;
            assertThat(GeometrySequences.autoTurn(vendor, to, pauses::add)).isEqualTo(to);
            assertThat(sent()).containsExactly(call, "autoReverse", "autoReverse", "autoReverse", "autoReverse");
            assertThat(pauses).containsExactly(150L, 150L, 150L);
            pauses.clear();
            auto = !to;
            slow = 100;
            assertWithMessage("a vendor that does not turn it").that(GeometrySequences.autoTurn(vendor, to, pauses::add)).isEqualTo(!to);
            assertThat(sent()).hasSize(1 + GeometrySequences.AUTO_READ_TRIES);
            assertThat(pauses).hasSize(GeometrySequences.AUTO_READ_TRIES - 1);
            pauses.clear();
            slow = 0;
        }
    }

    // ------------------------------------------------------------------ how the projector stands
    @Test
    void tableAndCeilingEndTheAutoFlipAndKeepFrontAndRear() throws Exception {
        int[][] ways = {{Placement.FRONT_DESK, Placement.FRONT_CEILING}, {Placement.REAR_DESK, Placement.REAR_CEILING}};
        for (int[] w : ways) {
            put = w[0];
            assertThat(GeometrySequences.placement(vendor, true)).isEqualTo(w[1]);
            assertThat(sent()).containsExactly("autoReverseOff", "putModeSet [" + w[1] + "]").inOrder();
            assertThat(GeometrySequences.placement(vendor, false)).isEqualTo(w[0]);
            assertThat(sent()).containsExactly("autoReverseOff", "putModeSet [" + w[0] + "]").inOrder();
            assertThat(GeometrySequences.ceilingConfirmed(vendor)).isEqualTo(w[1]);
            assertThat(sent()).containsExactly("autoReverseOff", "putModeSet [" + w[1] + "]", "pushPullScreenOff").inOrder();
        }
        stubborn = true;
        assertWithMessage("a vendor that keeps its own").that(GeometrySequences.placement(vendor, false)).isEqualTo(Placement.REAR_CEILING);
    }

    /** The picture turns over for everybody in the room, so the ceiling is asked for once, and only when it is new. */
    @Test
    void onlyANewCeilingIsAskedFor() {
        for (int now : new int[] {Placement.FRONT_DESK, Placement.REAR_DESK}) assertThat(GeometrySequences.ceilingNeedsConfirm(now)).isTrue();
        for (int now : new int[] {Placement.FRONT_CEILING, Placement.REAR_CEILING}) assertThat(GeometrySequences.ceilingNeedsConfirm(now)).isFalse();
    }

    @Test
    void theRearSwitchKeepsTableAndCeiling() throws Exception {
        assertThat(GeometrySequences.rear(vendor, true)).isEqualTo(Placement.REAR_DESK);
        assertThat(GeometrySequences.rear(vendor, false)).isEqualTo(Placement.FRONT_DESK);
        put = Placement.FRONT_CEILING;
        assertThat(GeometrySequences.rear(vendor, true)).isEqualTo(Placement.REAR_CEILING);
        assertThat(sent()).containsExactly("putModeSet [2]", "putModeSet [0]", "putModeSet [3]").inOrder();
    }

    // ------------------------------------------------------------------ the level angles
    /** The vendor measures only while it is told to every few seconds, and the row that is off the screen says nothing. */
    @Test
    void theAnglesAreMeasuredWhileTheyAreOnTheScreen() throws Exception {
        GeometrySequences.AngleWatch watch = new GeometrySequences.AngleWatch(vendor);
        watch.beat();
        watch.stop();
        assertThat(sent()).isEmpty();
        assertThat(watch.read()).isNull();
        watch.start();
        watch.start();
        assertThat(watch.read()).isEqualTo(attitude);
        watch.beat();
        assertThat(sent()).containsExactly("motionCalSet [true]", "motionCalSet [true]");
        watch.stop();
        watch.beat();
        assertThat(watch.read()).isNull();
        assertThat(sent()).containsExactly("motionCalSet [false]");
    }

    /** The row of the keystone after a move is on the same page: a press on it ends the pause first, and the end of the page adds nothing. */
    @Test
    void aPressOnTheKeystoneEndsItsPause() throws Exception {
        GeometryOwed.install(GeometryOwed.memory());
        on.add(HalToggle.MOVE_AK);
        GeometrySequences.AngleWatch watch = new GeometrySequences.AngleWatch(vendor);
        watch.start();
        assertThat(GeometryOwed.moveAkPaused()).isTrue();
        assertThat(sent()).containsExactly("moveAkTriggerSet [false]", "motionCalSet [true]").inOrder();
        watch.resume();
        assertThat(GeometryOwed.moveAkPaused()).isFalse();
        assertThat(sent()).containsExactly("moveAkTriggerSet [true]");
        watch.stop();
        assertThat(sent()).containsExactly("motionCalSet [false]");
    }
}
