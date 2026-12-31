// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lumen.aipq.PictureHold;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.picture.PictureChecks;
import org.lumen.projector.picture.PictureHal;

/**
 * The rule of the light at f/5.5 and f/7 alone, call by call: which level goes out, which one is kept, and that none is above the light that the
 * stock has there. NarrowLightTest has the same through the menu. The vendor here forces its full light at a narrow stop and stores what it is told.
 */
public final class IrisLightTest {
    private static final int F2 = 20, F3 = 30, F35 = 35, F4 = 40, F55 = 55, F7 = 70, DYNAMIC = 0;
    private static final int TOP_55 = 8, TOP_70 = 6, FORCED = 10, MOVIE = 9, GAME = 26, DAY = 38, OFFICE = 25, OWN = 100;
    /** As the X50 Ultra has them. The unit of the test has tables for the modes 0, 16 and 24 of the light. */
    private static final String ROWS = "G0111\tlight\tlamp boost picture.iris picture.dynamic_black\nG0111\tpicture.iris\tf2 f3 f4 f5_5 f7 dynamic\n"
            + "G0111\tlumens_mode.0\t1 4 9 10\nG0111\tlumens_mode.12\t25\nG0111\tlumens_mode.16\t26 2\nG0111\tlumens_mode.24\t27 38 39\n", MODES = "picture.mode\tmovie\t9\tnode\n";

    @TempDir Path dir;

    private final Map<String, Integer> kept = new HashMap<>();
    /** The store of the app: full, or gone. */
    private boolean full, broken;
    private final PictureHold.Store store = new PictureHold.Store() {
        @Override public int get(String key, int none) {
            if (broken) throw new IllegalStateException("gone");
            return kept.getOrDefault(key, none);
        }

        @Override public boolean put(String key, int value) {
            if (broken) throw new IllegalStateException("gone");
            if (!full) kept.put(key, value);
            return true;
        }
    };

    private final List<String> sent = new ArrayList<>();
    private int iris = F4, stored = 4, runs = 4, picture = MOVIE;
    private boolean stubborn, lost;
    private final PictureHal vendor = (PictureHal) Proxy.newProxyInstance(PictureHal.class.getClassLoader(), new Class<?>[] {PictureHal.class}, (proxy, m, args) -> {
        switch (m.getName()) {
            case "irisLevel": return iris;
            case "lightLevel": return stored;
            case "pictureMode": return picture;
            case "lensDispMode": return PictureHal.LENS_DISP_NORMAL;
            case "irisLevelSet":
                sent.add("iris " + args[0]);
                iris = (int) args[0];
                runs = iris == F55 || iris == F7 || iris == DYNAMIC ? FORCED : stored;
                return null;
            case "lightLevelSet":
                sent.add("light " + args[0]);
                if (lost) throw new IllegalStateException("lost");
                if (!stubborn) stored = runs = (int) args[0];
                return null;
            default: throw new AssertionError(m.getName());
        }
    });
    private final List<Long> checks = new ArrayList<>();

    @BeforeEach
    void aUnitWithItsTables() throws IOException {
        ModelMenu.load(name -> new ByteArrayInputStream((name.equals(ModelMenu.ROWS) ? ROWS : MODES).getBytes(StandardCharsets.UTF_8)));
        IrisLight.unitDir(LaserTables.unit(dir, TOP_55, TOP_70));
        IrisLight.use(store);
        PictureChecks.use(IrisLight.LIGHT);
        PictureChecks.checks(checks::add);
        assertThat(IrisLight.LIGHT.offer("G0111")).isTrue();
    }

    @AfterEach
    void theStockAgain() {
        IrisLight.use(null);
        IrisLight.unitDir(new File(UnitLaserTables.DIR));
        IrisLight.offer(null);
        PictureChecks.use(null);
        PictureChecks.checks(null);
        ModelMenu.use(Map.of());
    }

    private List<String> sent() {
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    private void option(boolean on) throws Exception { assertThat(IrisLight.LIGHT.optionSet(vendor, on, true)).isTrue(); }

    private int goes(int to) throws Exception { return IrisLight.LIGHT.irisSend(vendor, to, true); }

    private int lamp(int level) throws Exception { return IrisLight.LIGHT.lightSend(vendor, level, true); }

    /** The option is on, the open iris has level 4 and the narrow stops {@code level}. */
    private void lowered(int stop, int level) throws Exception {
        option(true);
        goes(stop);
        assertThat(lamp(level)).isEqualTo(level);
        sent();
    }

    /** The iris has moved, and the vendor has put its full light on. The checks are what brings the level of the user then. */
    @Test
    void aLevelThatGetsLostBehindTheIrisComesWithTheChecks() throws Exception {
        lowered(F7, 5);
        goes(F4);
        checks.clear();
        lost = true;
        assertThrows(IllegalStateException.class, () -> goes(F7));
        assertThat(runs).isEqualTo(FORCED);
        assertThat(checks).hasSize(PictureHold.CHECKS_MS.length);
        lost = false;
        assertThat(IrisLight.LIGHT.check(vendor, true)).isEqualTo(PictureHold.WRITTEN);
        assertThat(runs).isEqualTo(5);
    }

    // ------------------------------------------------------------------ who has it
    @Test
    void itIsOfferedOnlyWithALevelToGoDownToAtBothStops() {
        assertThat(IrisLight.LIGHT.top(F55)).isEqualTo(TOP_55);
        assertThat(IrisLight.LIGHT.top(F7)).isEqualTo(TOP_70);
        for (int other : new int[] {F2, F4, DYNAMIC, 50}) assertThat(IrisLight.LIGHT.top(other)).isEqualTo(0);
        for (int[] tops : new int[][] {{0, TOP_70}, {TOP_55, 0}}) {
            LaserTables.unit(dir, tops[0], tops[1]);
            assertThat(IrisLight.offer("G0111")).isFalse();
            assertThat(IrisLight.top(F55) + IrisLight.top(F7)).isEqualTo(0);
        }
        LaserTables.unit(dir, 1, 1);
        assertThat(IrisLight.offer("G0111")).isTrue();
        assertThat(IrisLight.LIGHT.offer(null)).isFalse();
        assertThat(IrisLight.top(F55) + IrisLight.top(F7)).isEqualTo(0);
    }

    /** The light is free only at a narrow stop and in a picture whose table was read: of any other nobody knows how bright a level is. */
    @Test
    void theLightIsFreeOnlyWhereItsTableIsKnown() throws Exception {
        for (int stop : new int[] {F55, F7}) {
            assertThat(IrisLight.LIGHT.narrow(stop)).isTrue();
            for (int mode : new int[] {MOVIE, GAME, DAY}) {
                picture = mode;
                assertThat(IrisLight.LIGHT.free(vendor, stop)).isTrue();
            }
            for (int mode : new int[] {OFFICE, OWN}) {
                picture = mode;
                assertThat(IrisLight.LIGHT.free(vendor, stop)).isFalse();
            }
        }
        picture = MOVIE;
        for (int open : new int[] {F2, F4, DYNAMIC}) {
            assertThat(IrisLight.LIGHT.narrow(open)).isFalse();
            assertThat(IrisLight.LIGHT.free(vendor, open)).isFalse();
        }
        IrisLight.offer(null);
        assertThat(IrisLight.LIGHT.free(vendor, F55)).isFalse();
    }

    // ------------------------------------------------------------------ the levels
    @Test
    void withoutTheOptionOnlyTheIrisGoesOut() throws Exception {
        assertThat(IrisLight.LIGHT.on()).isFalse();
        assertThat(goes(F55)).isEqualTo(F55);
        goes(F4);
        assertThat(sent()).containsExactly("iris 55", "iris 40").inOrder();
        assertThat(kept).isEmpty();
        assertThat(checks).isEmpty();
    }

    @Test
    void untilTheUserLowersItTheLightIsThatOfTheStock() throws Exception {
        option(true);
        assertThat(IrisLight.LIGHT.on()).isTrue();
        assertThat(IrisLight.LIGHT.holding()).isFalse();
        goes(F55);
        assertThat(sent()).containsExactly("iris 55");
        assertThat(runs).isEqualTo(FORCED);
        assertThat(IrisLight.LIGHT.shown(F55)).isEqualTo(TOP_55);
        assertThat(IrisLight.LIGHT.check(vendor, true)).isEqualTo(PictureHold.SKIPPED);
        assertThat(checks).isEmpty();
        assertThat(lamp(6)).isEqualTo(6);
        assertThat(IrisLight.LIGHT.holding()).isTrue();
        assertThat(IrisLight.LIGHT.shown(F55)).isEqualTo(6);
        assertThat(IrisLight.LIGHT.shown(F7)).isEqualTo(TOP_70);
    }

    @Test
    void eachIrisHasItsOwnLevel() throws Exception {
        lowered(F55, 5);
        assertThat(goes(F7)).isEqualTo(F7);
        assertThat(sent()).containsExactly("iris 70", "light 5").inOrder();
        for (int open : new int[] {F2, F3, F35, F4}) {
            assertThat(goes(open)).isEqualTo(open);
            assertWithMessage("f/" + open / 10.0).that(runs).isEqualTo(4);
            goes(F55);
            assertThat(runs).isEqualTo(5);
        }
        assertWithMessage("a check for the late threads of the vendor").that(checks).isNotEmpty();
    }

    /** The user turns the option on while the iris is narrow already: the level of the open iris is the one that the vendor has stored. */
    @Test
    void theOpenLevelIsKeptAlsoWhenTheIrisWasNarrowBefore() throws Exception {
        goes(F55);
        option(true);
        lamp(6);
        goes(F4);
        assertThat(runs).isEqualTo(4);
    }

    /** The user has changed the level of the open iris since. */
    @Test
    void theOpenLevelIsTheLastOneOfTheUser() throws Exception {
        lowered(F55, 5);
        goes(F4);
        stored = runs = 7;
        goes(F2);
        sent();
        goes(F55);
        goes(F4);
        assertThat(runs).isEqualTo(7);
        assertThat(sent()).containsExactly("iris 55", "light 5", "iris 40", "light 7").inOrder();
    }

    @Test
    void aLevelAboveTheTopOfTheStopIsLowered() throws Exception {
        lowered(F55, 8);
        goes(F7);
        assertThat(runs).isEqualTo(TOP_70);
        assertThat(IrisLight.LIGHT.check(vendor, true)).isEqualTo(PictureHold.WRITTEN);
        assertThat(sent()).containsExactly("iris 70", "light 6", "light 6").inOrder();
        assertWithMessage("the choice of the user for f/5.5 is still there").that(kept.get(IrisLight.NARROW)).isEqualTo(8);
        for (int damaged : new int[] {-1, 0, 11}) {
            kept.put(IrisLight.NARROW, damaged);
            assertThat(IrisLight.LIGHT.holding()).isFalse();
            assertThat(IrisLight.narrowLevel(F55)).isEqualTo(0);
        }
        for (int level : new int[] {1, 10}) {
            kept.put(IrisLight.NARROW, level);
            assertThat(IrisLight.narrowLevel(F55)).isEqualTo(Math.min(level, TOP_55));
        }
        assertThat(IrisLight.narrowLevel(F4)).isEqualTo(0);
    }

    /** The vendor opens the iris with the stored level: a narrow level above the open one would flash on the wall. */
    @Test
    void theLightGoesDownBeforeTheIrisOpensAndUpAfterIt() throws Exception {
        lowered(F55, 6);
        goes(F4);
        assertThat(sent()).containsExactly("light 4", "iris 40").inOrder();
        assertThat(kept.get(IrisLight.OPEN)).isEqualTo(0);
        lowered(F55, 3);
        goes(F4);
        assertThat(sent()).containsExactly("iris 40", "light 4").inOrder();
        lowered(F55, 4);
        goes(F4);
        assertWithMessage("the same level at both").that(sent()).containsExactly("iris 40");
    }

    /** No narrow level is known to run there, so nothing goes down first. */
    @Test
    void whereTheTableIsNotKnownNothingIsSentBesideTheIris() throws Exception {
        lowered(F55, 6);
        picture = OFFICE;
        goes(F7);
        assertThat(sent()).containsExactly("iris 70");
        assertThat(IrisLight.LIGHT.check(vendor, true)).isEqualTo(PictureHold.SKIPPED);
        goes(F4);
        assertThat(sent()).containsExactly("iris 40", "light 4").inOrder();
    }

    @Test
    void theDynamicIrisIsTheVendors() throws Exception {
        lowered(F55, 6);
        assertThat(goes(DYNAMIC)).isEqualTo(DYNAMIC);
        assertThat(IrisLight.LIGHT.check(vendor, true)).isEqualTo(PictureHold.SKIPPED);
        assertThat(sent()).containsExactly("iris 0");
        goes(F4);
        assertThat(sent()).containsExactly("iris 40", "light 4").inOrder();
        assertThat(IrisLight.LIGHT.check(null, true)).isEqualTo(PictureHold.SKIPPED);
    }

    // ------------------------------------------------------------------ what gets lost
    @Test
    void aLevelThatTheVendorDidNotTakeIsNotKept() throws Exception {
        lowered(F55, 6);
        stubborn = true;
        assertThat(lamp(5)).isEqualTo(6);
        assertThat(kept.get(IrisLight.NARROW)).isEqualTo(6);
        stored = 9;
        assertThat(IrisLight.LIGHT.check(vendor, true)).isEqualTo(PictureHold.FAILED);
        goes(F4);
        assertWithMessage("the open level is owed until it stands").that(kept.get(IrisLight.OPEN)).isEqualTo(4);
    }

    /** The first level that the vendor had stored is the one of the user, however often the narrow ones change. */
    @Test
    void theOpenLevelIsKeptOnce() throws Exception {
        lowered(F55, 6);
        lamp(5);
        IrisLight.LIGHT.check(vendor, true);
        goes(F7);
        assertThat(kept.get(IrisLight.OPEN)).isEqualTo(4);
        kept.clear();
        option(true);
        iris = F55;
        stored = 11;
        lamp(3);
        assertWithMessage("what the vendor had was no level").that(kept).doesNotContainKey(IrisLight.OPEN);
    }

    @Test
    void anOptionThatCannotBeKeptIsNotOn() throws Exception {
        full = true;
        assertThat(IrisLight.LIGHT.optionSet(vendor, true, true)).isFalse();
        full = false;
        broken = true;
        assertThat(IrisLight.LIGHT.optionSet(vendor, true, true)).isFalse();
        assertThat(IrisLight.LIGHT.on()).isFalse();
        broken = false;
        IrisLight.use(null);
        assertThat(IrisLight.LIGHT.optionSet(vendor, true, true)).isFalse();
        assertThat(sent()).isEmpty();
    }

    // ------------------------------------------------------------------ on and off again
    @Test
    void offGivesTheOpenLevelAndTheLightOfTheStockBack() throws Exception {
        lowered(F55, 6);
        option(false);
        assertThat(sent()).containsExactly("light 4", "iris 55").inOrder();
        assertThat(runs).isEqualTo(FORCED);
        assertThat(stored).isEqualTo(4);
        assertThat(kept.get(IrisLight.OPEN)).isEqualTo(0);
        option(true);
        assertWithMessage("the level of the user is remembered").that(sent()).containsExactly("light 6");
        lamp(4);
        sent();
        option(false);
        assertWithMessage("the stored level is right, the light is not").that(sent()).containsExactly("iris 55");
        assertThat(runs).isEqualTo(FORCED);
    }

    @Test
    void offWhereNothingIsHeldSendsNothing() throws Exception {
        lowered(F55, 6);
        goes(F4);
        sent();
        kept.put(IrisLight.OPEN, 9);
        option(false);
        assertThat(sent()).isEmpty();
        assertThat(kept.get(IrisLight.OPEN)).isEqualTo(0);
        kept.clear();
        option(true);
        goes(F55);
        sent();
        kept.put(IrisLight.OPEN, 0);
        option(false);
        assertWithMessage("no level was chosen, so the light of the stock runs already").that(sent()).isEmpty();
    }

    /** With the dynamic iris the vendor's own chain has to run again after the stored level went back. */
    @Test
    void offAtTheDynamicIris() throws Exception {
        lowered(F55, 6);
        goes(DYNAMIC);
        sent();
        option(false);
        assertThat(sent()).containsExactly("light 4", "iris 0").inOrder();
        option(true);
        assertThat(sent()).isEmpty();
        option(false);
        assertThat(sent()).isEmpty();
        option(true);
        kept.put(IrisLight.OPEN, stored);
        option(false);
        assertWithMessage("the open level is stored already").that(sent()).isEmpty();
        assertThat(kept.get(IrisLight.OPEN)).isEqualTo(0);
    }

    @Test
    void everyStopButTheNarrowOnesAndTheDynamicIsOpen() {
        for (int stop : new int[] {F2, F3, F35, F4}) assertThat(IrisLight.open(stop)).isTrue();
        for (int stop : new int[] {F55, F7, DYNAMIC, 50}) assertThat(IrisLight.open(stop)).isFalse();
        assertThat(Arrays.asList(IrisLight.F5_5, IrisLight.F7)).containsExactly(F55, F7).inOrder();
    }
}
