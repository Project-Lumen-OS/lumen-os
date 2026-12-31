// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.hal.StereoGmpf;

/**
 * The light that a Store module dims: the one call for it, never stored, the way back to the level of the user, and when the module has to leave
 * the light alone. The faults: a light that stays low after the module, one above the level of the user, two that fight over the light.
 */
public final class RuntimeLightTest {
    private static final int MODE = 3, GAME_ON = 0, GAME_OFF = 1;

    private final List<String> sent = new ArrayList<>();
    private int level = 7, hdr, threeD = StereoGmpf.FORMAT_OFF, black;
    private int[] game = {GAME_OFF, 0, 0};
    private boolean on = true, refuses, mute, blackFrame, blackStays, blackSaysNo;
    private String mark = "";
    private final DimHal vendor = new DimHal() {
        @Override public int lightLevel() { return level; }

        @Override public int lightMode() { return MODE; }

        @Override public boolean userLight(int mode, int permille) {
            sent.add(mode + " " + permille);
            return !refuses;
        }

        @Override public int hdrType() {
            if (mute) throw new IllegalStateException("no answer");
            return hdr;
        }

        @Override public int format3d() { return threeD; }

        @Override public int[] gameProp() { return game; }

        @Override public int dynamicBlack() { return black; }

        @Override public boolean dynamicBlackSet(boolean to) {
            if (!blackStays) black = to ? 1 : 0;
            sent.add("dynamic black " + to);
            return !blackStays && !blackSaysNo;
        }

        @Override public int dynamicBlackLevel() { return 1; }

        @Override public boolean screenOn() { return on; }
    };
    private final RuntimeLight.Light light = new RuntimeLight.Light(vendor, () -> blackFrame);
    private final List<Runnable> vendorThread = new ArrayList<>();

    /** The app starts, over the mark that the one before has left. */
    private void starts() {
        RuntimeLight.install(vendor, new RuntimeLight.Mark() {
            @Override public String get() { return mark; }

            @Override public void set(String v) { mark = v; }
        }, vendorThread::add);
        works();
    }

    private void works() {
        while (!vendorThread.isEmpty()) vendorThread.remove(0).run();
    }

    @AfterEach
    void nobodyHoldsIt() { DbleSwitch.SHARED.install(null, null); }

    @Test
    void theLevelOfTheUserIsTheFullLight() throws Exception {
        for (int l = 0; l <= 10; l++) {
            level = l;
            assertThat(light.user()).isEqualTo(100 * l);
            sent.clear();
            light.restore();
            assertThat(sent).containsExactly(MODE + " " + 100 * l);
        }
        for (int none : new int[] {-1, 11}) {
            level = none;
            assertThat(light.user()).isEqualTo(-1);
            sent.clear();
            assertThrows(IllegalStateException.class, light::restore);
            assertWithMessage("a level that is none is not sent").that(sent).isEmpty();
        }
    }

    @Test
    void aDimStaysOnTheScaleAndARefusalIsHeard() throws Exception {
        light.set(420);
        light.set(-5);
        light.set(1200);
        assertThat(sent).containsExactly("3 420", "3 0", "3 1000").inOrder();
        refuses = true;
        assertThrows(IllegalStateException.class, () -> light.set(420));
        assertThrows(IllegalStateException.class, light::restore);
    }

    /** Each of these has a light of its own. What an ordinary film answers is in the fields above: for 2D the vendor says 1, and an add-on that took that for 3D never dimmed. */
    @Test
    void theLightIsTheProjectorsInThese() {
        assertThat(light.paused()).isFalse();
        Runnable[] own = {() -> blackFrame = true, () -> on = false, () -> hdr = 1, () -> threeD = StereoGmpf.FORMAT_SBS, () -> threeD = StereoGmpf.FORMAT_TB, () -> threeD = StereoGmpf.FORMAT_FRAME_PACKING, () -> game = new int[] {GAME_ON, 0, 2}, () -> mute = true};
        for (int i = 0; i < own.length; i++) {
            own[i].run();
            assertWithMessage("" + i).that(light.paused()).isTrue();
            blackFrame = mute = false;
            on = true;
            hdr = 0;
            threeD = StereoGmpf.FORMAT_OFF;
            game = new int[] {GAME_OFF, 0, 0};
        }
        assertThat(light.paused()).isFalse();
    }

    /** The vendor turns its dynamic black on again at a new signal: it goes off on the thread of the vendor's calls, and the module goes on. */
    @Test
    void theDynamicBlackOfTheVendorGoesOffAgainAndTheUsersStays() {
        black = 1;
        starts();
        RuntimeLight.dbleOff();
        assertThat(black).isEqualTo(0);
        black = 1;
        assertThat(light.paused()).isFalse();
        assertWithMessage("not on the thread of the module").that(black).isEqualTo(1);
        works();
        assertThat(black).isEqualTo(0);
        assertThat(light.paused()).isFalse();
        assertThat(vendorThread).isEmpty();
        black = 1;
        DbleSwitch.SHARED.user(true);
        assertWithMessage("the user wants it").that(light.paused()).isTrue();
        RuntimeLight.dbleBack();
        assertThat(black).isEqualTo(1);
        assertThat(mark).isEmpty();
    }

    /** The vendor refuses the way back: the mark stays, or the user's dynamic black would be off until he turned it on himself. */
    @Test
    void aRefusedWayBackKeepsTheMark() {
        black = 1;
        starts();
        RuntimeLight.dbleOff();
        blackStays = true;
        RuntimeLight.dbleBack();
        assertThat(mark).isEqualTo("1");
        assertThat(RuntimeLight.dbleOwed()).isTrue();
        blackStays = false;
        blackSaysNo = true;
        RuntimeLight.dbleBack();
        assertWithMessage("it says no and does it: what it reads counts, as in the stock").that(mark).isEmpty();
        assertThat(black).isEqualTo(1);
        assertThat(RuntimeLight.dbleOwed()).isFalse();
    }

    /** The app died while a module held the dynamic black off. */
    @Test
    void whatADeadAppHeldOffComesBackAtTheStart() {
        mark = "1";
        starts();
        assertThat(black).isEqualTo(1);
        assertThat(mark).isEmpty();
    }
}
