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
    private static final String BOOST = CoreProtocol.LIGHT_BOOST, IRIS = CoreProtocol.LIGHT_IRIS, LASER = "laser";

    private final List<String> sent = new ArrayList<>();
    private int level = 7, hdr, threeD = StereoGmpf.FORMAT_OFF, black;
    private int[] game = {GAME_OFF, 0, 0};
    private boolean on = true, refuses, mute, blackFrame;
    /** Why the vendor has a light of its own, whether it tells it, and how often it was asked. */
    private String own;
    private boolean ownMute;
    private int ownAsked;
    private final DimHal vendor = new DimHal() {
        @Override public int lightLevel() { return level; }

        @Override public int lightMode() { return MODE; }

        @Override public boolean userLight(int mode, int permille) {
            sent.add(mode + " " + permille);
            return !refuses;
        }

        @Override public String ownLight() {
            ownAsked++;
            if (ownMute) throw new IllegalStateException("no answer");
            return own;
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
    private final RuntimeLight.Light light = new RuntimeLight.Light(vendor, () -> blackFrame, () -> time, new StateLog(() -> time, lines::add));
    private final Map<String, Boolean> marks = new HashMap<>();
    /** The hand of Lumen Core on that light. */
    private final LightGovernor core = new LightGovernor(new CoreLight(light, new CoreLight.Off() {
        @Override public void off() { }

        @Override public void on() { }

        @Override public boolean userOff() { return false; }
    }), CoreLight.LIMITS, new LightGovernor.Journal() {
        @Override public boolean owed(String kind) { return marks.getOrDefault(kind, false); }

        @Override public void owe(String kind, boolean held) { marks.put(kind, held); }
    }, () -> time, null);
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
        CoreLight.governedBy(null, null);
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
        assertThat(paused()).isFalse();
        for (int permille : new int[] {500, 200, 0}) dims(permille);
        core.call("back", null, LASER);
        assertThat(sent).containsExactly("3 500", "3 200", "3 0", "3 700").inOrder();
        assertThat(marks).containsExactly(LightGovernor.DIM, false);
    }

    /** What Dynamic laser hears when it asks whether it may dim. */
    private boolean paused() throws Exception { return (boolean) core.call("state", null, LASER).get(CoreProtocol.KEY_PAUSED); }

    /** One step of it. */
    private void dims(int permille) throws Exception {
        core.call("dim", Map.of(CoreProtocol.KEY_PERMILLE, permille), LASER);
        time += CoreLight.LIMITS.writeMs;
    }

    /** A choice in the menu for which the vendor puts a light on: from then on {@code why} is told, and the level {@code told}. {@code meanwhile}: what happens during the call. */
    private void chooses(String why, int told, Runnable meanwhile) throws Exception {
        CoreLight.governedBy(core, light);
        CoreLight.lights(() -> {
            sent.clear();                                                          // none of them is on the light any more
            own = why;
            level = told;
            meanwhile.run();
            return true;
        });
    }

    /**
     * The user turns the Boost on, or closes the iris, in the middle of a dark scene. The vendor puts its own light on for it. Whatever level it
     * tells then, nothing that the add-on does or lets go of may take that light away.
     */
    @Test
    void theLightThatTheVendorPutsOnInTheMiddleOfADimStays() throws Exception {
        for (String why : new String[] {BOOST, IRIS}) {
            for (int told : new int[] {6, 10, 11}) {
                chooses(null, 6, () -> { });
                dims(200);
                chooses(why, told, () -> { });
                assertThrows(IllegalStateException.class, () -> dims(100));
                assertWithMessage(why).that(paused()).isTrue();
                core.call("back", null, LASER);
                time += CoreLight.LIMITS.leaseMs + 1;
                core.tick();
                assertWithMessage(why + " " + told).that(sent).isEmpty();
                assertWithMessage(why + " " + told).that(marks).containsExactly(LightGovernor.DIM, false);
            }
        }
    }

    /** A dim on its way while the vendor puts its light on may be the last word of the two. */
    @Test
    void aDimThatComesWithTheChoiceOfTheUserDoesNotStay() throws Exception {
        chooses(null, 6, () -> { });
        dims(300);
        chooses(IRIS, 6, () -> {
            try {
                light.set(200);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        assertThat(paused()).isTrue();
        core.call("back", null, LASER);
        assertThat(sent).containsExactly("3 200", "3 1000").inOrder();
    }

    /** Nobody has told Lumen of it. The add-on dims until the light is looked at again, and then the most that its call can bring comes back and not the stored level. */
    @Test
    void aLightOfTheVendorThatNobodyToldOfIsSeenWithTheNextLook() throws Exception {
        for (String why : new String[] {BOOST, IRIS}) {
            chooses(null, 6, () -> { });
            assertThat(paused()).isFalse();
            dims(300);
            own = why;
            sent.clear();
            dims(200);
            assertWithMessage("not with every frame").that(paused()).isFalse();
            time += CoreLight.LIMITS.userMs;
            assertThat(paused()).isTrue();
            core.call("back", null, LASER);
            assertWithMessage(why).that(sent).containsExactly("3 200", "3 1000").inOrder();
            core.call("back", null, LASER);
            light.restore();
            assertWithMessage(why + ", once").that(sent).hasSize(2);
        }
    }

    /** An add-on asks ten times a second, and each question to the vendor holds its thread. */
    @Test
    void whoseLightItIsIsAskedAsOftenAsTheLevelOfTheUser() {
        for (long end = time + CoreLight.LIMITS.userMs; time < end; time += 100) assertThat(light.pause()).isNull();
        assertThat(ownAsked).isEqualTo(1);
        assertThat(light.pause()).isNull();
        assertThat(ownAsked).isEqualTo(2);
        ownMute = true;
        light.changed();
        assertThat(light.pause()).isNotNull();
        assertThat(lines).contains("add-ons may not dim the light: unread");
        ownMute = false;
        assertWithMessage("asked again at once").that(light.pause()).isNull();
    }

    /** The light must not stay low for a question that has no answer. */
    @Test
    void aVendorThatDoesNotTellWhoseLightItIsGetsTheLevelOfTheUser() throws Exception {
        light.set(200);
        ownMute = true;
        light.restore();
        assertThat(sent).containsExactly("3 200", "3 700").inOrder();
        light.changed();
        assertThrows(IllegalStateException.class, () -> light.set(200));
        assertThat(sent).hasSize(2);
    }

    /** The full light of the vendor's own is the ceiling of nobody's dim, and what the HUD shows. */
    @Test
    void aLightOfTheVendorsOwnIsTheFullOne() throws Exception {
        level = 11;
        own = BOOST;
        assertThat(light.user()).isEqualTo(1000);
        level = 6;
        own = IRIS;
        assertThat(light.user()).isEqualTo(1000);
    }

    /** Each of these has a light of its own. What an ordinary film answers is in the fields above: for 2D the vendor says 1, and an add-on that took that for 3D never dimmed. */
    @Test
    void theLightIsTheProjectorsInThese() throws Exception {
        assertThat(light.pause()).isNull();
        Runnable[] states = {() -> blackFrame = true, () -> on = false, () -> hdr = 1, () -> hdr = 6, () -> threeD = StereoGmpf.FORMAT_SBS, () -> threeD = StereoGmpf.FORMAT_TB,
                () -> threeD = StereoGmpf.FORMAT_FRAME_PACKING, () -> game = new int[] {GAME_ON, 0, 2}, () -> own = BOOST, () -> own = IRIS, () -> mute = true};
        String[] why = {"off", "off", "hdr", "hdr", "3d", "3d", "3d", "game", "boost", "iris", "unread"};
        lines.clear();
        for (int i = 0; i < states.length; i++) {
            states[i].run();
            light.changed();
            assertWithMessage("what the add-on hears").that(core.call("state", null, LASER)).containsAtLeast(CoreProtocol.KEY_PAUSED, true, CoreProtocol.KEY_REASON, why[i]);
            assertWithMessage("a problem report names it").that(lines).containsExactly("add-ons may not dim the light: " + why[i]);
            blackFrame = mute = false;
            on = true;
            hdr = 0;
            threeD = StereoGmpf.FORMAT_OFF;
            game = new int[] {GAME_OFF, 0, 0};
            own = null;
            light.changed();
            assertThat(core.call("state", null, LASER)).doesNotContainKey(CoreProtocol.KEY_REASON);
            assertThat(lines).containsExactly("add-ons may not dim the light: " + why[i], "the light is free for add-ons").inOrder();
            lines.clear();
            time += StateLog.SPAN_MS;
        }
        assertThat(light.pause()).isNull();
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
        assertThat(light.pause()).isNull();
        assertWithMessage("not on the thread of the module").that(black).isEqualTo(1);
        works();
        assertThat(black).isEqualTo(0);
        assertThat(light.pause()).isNull();
        assertThat(vendorThread).isEmpty();
        black = 1;
        DbleSwitch.SHARED.user(true);
        assertWithMessage("the user wants it").that(light.pause()).isNotNull();
        assertThat(lines).contains("add-ons may not dim the light: dble");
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
