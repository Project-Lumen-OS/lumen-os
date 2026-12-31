// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.core.LightGovernor;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.hal.StereoGmpf;
import org.lumen.projector.picture.PictureHolds;

/**
 * The light that a Store module dims: the one call for it, never stored, the way back to the level of the user, and when the module has to leave
 * the light alone. The faults: a light that stays low after the module, one above the level of the user, two that fight over the light.
 */
public final class RuntimeLightTest {
    private static final int MODE = 3, GAME_ON = 0, GAME_OFF = 1;

    private final List<String> sent = new ArrayList<>();
    private int level = 7, hdr, threeD = StereoGmpf.FORMAT_OFF, black;
    private int[] game = {GAME_OFF, 0, 0};
    private boolean on = true, refuses, mute, blackFrame;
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

        @Override public int dynamicBlackLevel() { return 1; }

        @Override public boolean screenOn() { return on; }
    };
    private final ThreeDBlack.Setting dble = new ThreeDBlack.Setting(
            new PictureHold.Field("dble", () -> true, new PictureHold.Part(() -> black, v -> black = v, 0, 1)), () -> false);
    private long time = 100_000;
    private final List<String> lines = new ArrayList<>();
    private final RuntimeLight.Light light = new RuntimeLight.Light(vendor, () -> blackFrame, new StateLog(() -> time, lines::add));
    private final List<Runnable> vendorThread = new ArrayList<>();
    private final Map<String, Integer> disk = new HashMap<>();

    /** The app starts, over what the one before has left on the disk. */
    private void starts() {
        PictureHolds.use(new PictureHold.Store() {
            @Override public int get(String key, int none) { return disk.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                disk.put(key, value);
                return true;
            }
        });
        RuntimeLight.install(() -> dble, vendorThread::add);
        works();
    }

    private void works() {
        while (!vendorThread.isEmpty()) vendorThread.remove(0).run();
    }

    @AfterEach
    void nobodyHoldsIt() {
        DbleSwitch.SHARED.install(() -> null);
        PictureHolds.use(null);
    }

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

    /** Dynamic laser in an ordinary film, through the hand of Core on the light: the dark scene is over, and the light is the user's again and not the lowest one. */
    @Test
    void aFilmWithDynamicLaserEndsAtTheLevelOfTheUser() throws Exception {
        Map<String, Boolean> marks = new HashMap<>();
        LightGovernor core = new LightGovernor(new CoreLight(light, new CoreLight.Off() {
            @Override public void off() { }

            @Override public void on() { }

            @Override public boolean userOff() { return false; }
        }), CoreLight.LIMITS, new LightGovernor.Journal() {
            @Override public boolean owed(String kind) { return marks.getOrDefault(kind, false); }

            @Override public void owe(String kind, boolean held) { marks.put(kind, held); }
        }, () -> time, null);
        assertThat(core.call("state", null, "laser")).containsEntry(CoreProtocol.KEY_PAUSED, false);
        for (int permille : new int[] {500, 200, 0}) {
            core.call("dim", Map.of(CoreProtocol.KEY_PERMILLE, permille), "laser");
            time += CoreLight.LIMITS.writeMs;
        }
        core.call("back", null, "laser");
        assertThat(sent).containsExactly("3 500", "3 200", "3 0", "3 700").inOrder();
        assertThat(marks).containsExactly(LightGovernor.DIM, false);
    }

    /** Each of these has a light of its own. What an ordinary film answers is in the fields above: for 2D the vendor says 1, and an add-on that took that for 3D never dimmed. */
    @Test
    void theLightIsTheProjectorsInThese() {
        assertThat(light.paused()).isFalse();
        Runnable[] own = {() -> blackFrame = true, () -> on = false, () -> hdr = 1, () -> threeD = StereoGmpf.FORMAT_SBS, () -> threeD = StereoGmpf.FORMAT_TB,
                () -> threeD = StereoGmpf.FORMAT_FRAME_PACKING, () -> game = new int[] {GAME_ON, 0, 2}, () -> mute = true};
        String[] why = {"it is off", "it is off", "HDR", "3D", "3D", "3D", "game mode", "the vendor does not answer"};
        lines.clear();
        for (int i = 0; i < own.length; i++) {
            own[i].run();
            assertWithMessage("" + i).that(light.paused()).isTrue();
            assertWithMessage("a problem report names it").that(lines).containsExactly("add-ons may not dim the light: " + why[i]);
            blackFrame = mute = false;
            on = true;
            hdr = 0;
            threeD = StereoGmpf.FORMAT_OFF;
            game = new int[] {GAME_OFF, 0, 0};
            assertThat(light.paused()).isFalse();
            assertThat(lines).containsExactly("add-ons may not dim the light: " + why[i], "the light is free for add-ons").inOrder();
            lines.clear();
            time += StateLog.SPAN_MS;
        }
        assertThat(light.paused()).isFalse();
        assertWithMessage("nothing has changed").that(lines).isEmpty();
    }

    /** The vendor turns its dynamic black on again at a new signal: it goes off on the thread of the vendor's calls, and the module goes on. */
    @Test
    void theDynamicBlackOfTheVendorGoesOffAgainAndTheUsersStays() {
        black = 1;
        starts();
        DbleSwitch.SHARED.off();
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
        assertThat(lines).contains("add-ons may not dim the light: the user has turned DBLE on");
        DbleSwitch.SHARED.back();
        assertThat(black).isEqualTo(1);
        assertThat(DbleSwitch.SHARED.owed()).isFalse();
    }

    /** The app died while a module held the dynamic black off. */
    @Test
    void whatADeadAppHeldOffComesBackAtTheStart() {
        black = 1;
        starts();
        DbleSwitch.SHARED.off();
        assertThat(black).isEqualTo(0);
        starts();
        assertThat(black).isEqualTo(1);
        assertThat(DbleSwitch.SHARED.owed()).isFalse();
    }
}
