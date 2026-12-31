// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.aipq.PictureHold.FAILED;
import static org.lumen.aipq.PictureHold.SAME;
import static org.lumen.aipq.PictureHold.SKIPPED;
import static org.lumen.aipq.PictureHold.WRITTEN;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Turn off DBLE in 3D and Turn off rainbow reduction in 3D: 3D glasses follow a light that the dynamic black dims. Both go off when 3D for glasses
 * starts, and the value of the user comes back in the picture that it was taken from. An add-on that holds DBLE off borrows it in the same way: what the
 * vendor stores for it would be the choice of the user from then on.
 */
final class ThreeDBlackTest {
    /** A projector that keeps a switch and a level for each input, picture mode and signal, as the vendor does. */
    private static final class Projector {
        final List<String> calls = new ArrayList<>();
        private final Map<String, int[]> pictures = new HashMap<>();
        int input, mode = 9, hdr, format3d = 1;
        /** The stock lets the user change it here. It takes a new value. It answers at all. */
        boolean allowed = true, takes = true, answers = true;
        /** The level that it falls to when the switch goes off, 0: it stays. */
        int levelWhenOff;

        /** The switch and the level of the picture on the screen. */
        int[] now() { return pictures.computeIfAbsent(input + "-" + mode + "-" + hdr, k -> new int[] {1, 3}); }

        private int read(int part) {
            if (!answers) throw new IllegalStateException("gone");
            calls.add(part == 0 ? "switch?" : "level?");
            return now()[part];
        }

        private void write(int part, int v) {
            calls.add((part == 0 ? "switch=" : "level=") + v);
            if (!takes) return;
            now()[part] = v;
            if (part == 0 && v == 0 && levelWhenOff != 0) now()[1] = levelWhenOff;
        }

        ThreeDBlack.Setting setting() {
            PictureHold.Field f = new PictureHold.Field("dble", () -> allowed, new PictureHold.Part(() -> read(0), v -> write(0, v), 0, 1),
                    new PictureHold.Part(() -> read(1), v -> write(1, v), 1, 3));
            return new ThreeDBlack.Setting(f, () -> format3d != 1, () -> input, () -> mode, () -> hdr);
        }

        void is(int sw, int level) { assertThat(now()).asList().containsExactly(sw, level).inOrder(); }

        void called(String... what) {
            assertThat(calls).containsExactlyElementsIn(what).inOrder();
            calls.clear();
        }
    }

    private final Projector p = new Projector();
    private final ThreeDBlack.Setting dble = p.setting();
    private final Kept kept = new Kept();
    private PictureHold hold = new PictureHold(kept);
    private ThreeDBlack option = new ThreeDBlack(hold, kept);

    @BeforeEach
    void on() { assertThat(option.option(true)).isTrue(); }

    private int starts() {
        p.format3d = 2;
        return option.look(true, dble);
    }

    private int ends() {
        p.format3d = 1;
        return option.look(false, dble);
    }

    /** Android starts the app again. */
    private void restarts() {
        hold = new PictureHold(kept);
        option = new ThreeDBlack(hold, kept);
    }

    // ------------------------------------------------------------------ a film in 3D
    @Test
    void withoutTheOption3dChangesNothing() {
        option.option(false);
        assertThat(option.active()).isFalse();
        assertThat(starts()).isEqualTo(SKIPPED);
        assertThat(ends()).isEqualTo(SKIPPED);
        p.called();
        assertThat(new ThreeDBlack(hold, new Kept()).on()).isFalse();
    }

    @Test
    void itIsOffForTheFilmAndBackAfterIt() {
        assertThat(starts()).isEqualTo(WRITTEN);
        p.is(0, 3);
        p.called("switch?", "level?", "switch=0", "switch?");
        assertThat(option.look(true, dble)).isEqualTo(SKIPPED);
        p.called();
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
        p.called("switch?", "switch=1", "switch?", "level?");
        assertThat(ends()).isEqualTo(SKIPPED);
        p.called();
    }

    /** A vendor may forget the level with the switch. */
    @Test
    void theLevelComesBackAsItWas() {
        for (int level : new int[] {3, 1}) {
            p.now()[1] = level;
            p.levelWhenOff = 4 - level;
            starts();
            p.is(0, 4 - level);
            p.calls.clear();
            assertThat(ends()).isEqualTo(WRITTEN);
            p.is(1, level);
            p.called("switch?", "switch=1", "switch?", "level?", "level=" + level, "level?");
        }
    }

    @Test
    void aLevelThatIsNotInTheMenuIsNotGivenBack() {
        p.now()[1] = 2;
        starts();
        p.now()[1] = 1;
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 1);
    }

    @Test
    void whatIsOffAlreadyIsNotOwed() {
        for (int off : new int[] {0, 2}) {
            p.now()[0] = off;
            assertThat(starts()).isEqualTo(SAME);
            assertThat(option.owesAny()).isFalse();
            assertThat(ends()).isEqualTo(SKIPPED);
            p.is(off, 3);
        }
    }

    /** Some picture modes have no such row in the stock. */
    @Test
    void whereTheStockLetsNobodyChangeItNothingIsWritten() {
        p.allowed = false;
        assertThat(starts()).isEqualTo(SKIPPED);
        ends();
        p.called();
        p.allowed = true;
        starts();
        p.allowed = false;
        p.calls.clear();
        assertThat(ends()).isEqualTo(SKIPPED);
        p.called();
        assertThat(option.active()).isTrue();
        p.allowed = true;
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    @Test
    void switchedOnByTheUserInTheFilmItStaysOn() {
        starts();
        p.now()[0] = 1;
        p.calls.clear();
        assertThat(option.look(true, dble)).isEqualTo(SKIPPED);
        assertThat(ends()).isEqualTo(SAME);
        p.called("switch?");
        assertThat(option.active()).isTrue();
        assertThat(option.owesAny()).isFalse();
    }

    // ------------------------------------------------------------------ 3D that ends with another picture
    /** Another input, HDR or picture mode ends 3D too, and there the vendor has values of its own. */
    @Test
    void itComesBackOnlyInThePictureThatItWasTakenFrom() {
        starts();
        p.calls.clear();
        p.input = 1;
        assertThat(ends()).isEqualTo(SKIPPED);
        p.input = 0;
        p.hdr = 1;
        assertThat(ends()).isEqualTo(SKIPPED);
        p.hdr = 0;
        p.mode = 1;
        assertThat(ends()).isEqualTo(SKIPPED);
        p.called();
        p.mode = 9;
        p.is(0, 3);
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    @Test
    void manyPicturesCanWaitForTheirValueAtOnce() {
        for (p.input = 0; p.input < ThreeDBlack.SLOTS; p.input++) {
            assertThat(starts()).isEqualTo(WRITTEN);
            int at = p.input;
            p.input = 100;
            ends();
            p.input = at;
        }
        assertThat(starts()).isEqualTo(FAILED);                                    // one more could not come back
        p.is(1, 3);
        ends();
        for (p.input = ThreeDBlack.SLOTS - 1; p.input >= 0; p.input--) {
            p.is(0, 3);
            assertThat(ends()).isEqualTo(WRITTEN);
            p.is(1, 3);
        }
        assertThat(option.owesAny()).isFalse();
    }

    // ------------------------------------------------------------------ the option, a restart
    @Test
    void switchedOffInTheFilmItStillGivesBack() {
        starts();
        assertThat(option.option(false)).isTrue();
        assertThat(option.active()).isTrue();
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
        assertThat(option.active()).isFalse();
    }

    @Test
    void switchedOnInTheFilmItActsAtOnce() {
        option.option(false);
        starts();
        option.option(true);
        assertThat(option.look(true, dble)).isEqualTo(WRITTEN);
        p.is(0, 3);
    }

    @Test
    void aRestartInTheFilmTakesNothingTwice() {
        starts();
        restarts();
        p.calls.clear();
        assertThat(starts()).isEqualTo(SKIPPED);
        p.called();
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
        starts();
        restarts();                                                                // the power went, and the film is over
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    // ------------------------------------------------------------------ failures
    @Test
    void aVendorThatRefusesIsAskedAgain() {
        p.takes = false;
        assertThat(starts()).isEqualTo(FAILED);
        assertThat(option.owesAny()).isFalse();
        ends();
        p.takes = true;
        starts();
        p.takes = false;
        assertThat(ends()).isEqualTo(FAILED);
        p.is(0, 3);
        p.takes = true;
        p.answers = false;
        assertThat(ends()).isEqualTo(FAILED);
        p.answers = true;
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    /** What cannot be written down could not come back after a crash. */
    @Test
    void whatCannotBeKeptIsNotTaken() {
        for (String key : new String[] {"dble_3d.0", "dble_3d.0.p0", "dble_3d.0.p1", "dble_3d.0.w0", "dble_3d.0.w2"}) {
            kept.refuses = key;
            assertThat(starts()).isEqualTo(FAILED);
            ends();
            p.called("switch?", "level?");
        }
        p.is(1, 3);
        kept.refuses = "";
        assertThat(option.option(false)).isFalse();
        ThreeDBlack nowhere = new ThreeDBlack(new PictureHold(null), null);
        assertThat(nowhere.option(true)).isFalse();
        assertThat(nowhere.look(true, dble)).isEqualTo(SKIPPED);
    }

    // ------------------------------------------------------------------ beside Same contrast and DBLE everywhere
    @Test
    void theSameValueEverywhereDoesNotFightIn3d() throws Exception {
        PictureHold.Field held = option.held(dble);
        hold.option(true, held);
        starts();
        p.calls.clear();
        assertThat(hold.check(held)).isEqualTo(SKIPPED);
        hold.chose(held);                                                          // the off of the film is not what the user wants everywhere
        p.called();
        ends();
        p.is(1, 3);
        p.now()[0] = 0;
        assertThat(hold.check(held)).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    /** Taken, and the picture is on the screen again without 3D: the value on the screen is still not the user's. */
    @Test
    void whatIsOwedIsNotHeld() throws Exception {
        PictureHold.Field held = option.held(dble);
        hold.option(true, held);
        starts();
        p.takes = false;
        ends();
        p.takes = true;
        p.calls.clear();
        assertThat(hold.check(held)).isEqualTo(SKIPPED);
        p.called();
        p.input = 1;                                                               // nothing is owed here
        p.now()[0] = 0;
        assertThat(hold.check(held)).isEqualTo(WRITTEN);
    }

    @Test
    void switchedOnInTheFilmItHoldsWhatComesBackAfterIt() throws Exception {
        PictureHold.Field held = option.held(dble);
        starts();
        hold.option(true, held);
        assertThat(kept.of("dble#0")).isNull();
        ends();
        assertThat(kept.of("dble#0")).isEqualTo(1);
        p.is(1, 3);
    }

    /** What the user changes in 3D is for 3D. */
    @Test
    void theHeldValueIsBackWithTheEndOf3d() throws Exception {
        option.option(false);
        PictureHold.Field held = option.held(dble);
        hold.option(true, held);
        starts();
        p.now()[0] = 0;
        assertThat(ends()).isEqualTo(SKIPPED);
        p.is(1, 3);
        hold.option(false, held);
        starts();
        p.now()[0] = 0;
        ends();
        p.is(0, 3);
    }

    /** The family looks after a change of the picture while one of the options has something to do. */
    @Test
    void itAsksForALookWhileItIsOnOrOwes() {
        List<Long> later = new ArrayList<>();
        hold.screenOn(later::add);
        assertThat(later).hasSize(2);
        starts();
        option.option(false);
        hold.screenOn(later::add);
        assertThat(later).hasSize(4);
        ends();
        hold.screenOn(later::add);
        assertThat(later).hasSize(4);
    }

    // ------------------------------------------------------------------ an add-on that holds it off
    private int takes() { return option.lend(dble); }

    private int letsGo() { return option.giveBack(dble); }

    /** Another picture is on the screen, and the app hears of it. */
    private int shows(int input, int mode, int hdr) {
        p.input = input;
        p.mode = mode;
        p.hdr = hdr;
        return option.look(false, dble);
    }

    /** One evening with an add-on: the vendor stores its off in three pictures, and in one of them the user had it off himself. */
    @Test
    void anAddOnLeavesEveryPictureAsTheUserHadIt() {
        option.option(false);
        assertThat(takes()).isEqualTo(WRITTEN);
        p.is(0, 3);
        assertThat(shows(0, 1, 0)).isEqualTo(SKIPPED);
        p.now()[0] = 0;
        assertThat(takes()).isEqualTo(SAME);
        shows(1, 9, 1);
        assertThat(takes()).isEqualTo(WRITTEN);
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
        assertThat(shows(0, 1, 0)).isEqualTo(SKIPPED);
        p.is(0, 3);
        assertThat(shows(0, 9, 0)).isEqualTo(WRITTEN);
        p.is(1, 3);
        assertThat(option.active()).isFalse();
    }

    /** The app looks once in a second, so a look that finds it off is one question. */
    @Test
    void whatTheVendorSwitchesOnAgainGoesOffAndIsOwedOnce() {
        assertThat(option.lent()).isFalse();
        takes();
        assertThat(option.lent()).isTrue();
        p.calls.clear();
        assertThat(takes()).isEqualTo(SAME);
        p.called("switch?");
        p.now()[0] = 1;
        assertThat(takes()).isEqualTo(WRITTEN);
        p.is(0, 3);
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
        assertThat(option.lent()).isFalse();
        assertThat(option.owesAny()).isFalse();
        assertThat(letsGo()).isEqualTo(SKIPPED);
    }

    /** The power goes, or the app dies: nobody holds it then, and the disk knows what the user had. */
    @Test
    void whatAnAddOnLeftBehindComesBackAfterARestart() {
        option.option(false);
        takes();
        restarts();
        assertThat(option.lent()).isFalse();
        assertThat(option.active()).isTrue();
        assertThat(shows(1, 9, 0)).isEqualTo(SKIPPED);
        assertThat(shows(0, 9, 0)).isEqualTo(WRITTEN);
        p.is(1, 3);
        takes();
        restarts();
        assertThat(letsGo()).isEqualTo(WRITTEN);                                   // the start gives it back at once
        p.is(1, 3);
    }

    /** In Dolby Vision the stock has no such row. An add-on holds it off there too, and so it has to come back there. */
    @Test
    void anAddOnAsksForNoRow() {
        p.allowed = false;
        assertThat(takes()).isEqualTo(WRITTEN);
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
        takes();
        restarts();
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    @Test
    void itStaysOffWhileEitherOfTheTwoWantsIt() {
        starts();
        assertThat(takes()).isEqualTo(SAME);
        assertThat(ends()).isEqualTo(SKIPPED);                                     // the add-on still has it
        p.is(0, 3);
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
        takes();
        assertThat(starts()).isEqualTo(SKIPPED);
        assertThat(letsGo()).isEqualTo(SKIPPED);                                   // the glasses still need it off
        p.is(0, 3);
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
        assertThat(option.owesAny()).isFalse();
    }

    /** The app starts again in 3D and has not looked at it yet. */
    @Test
    void aRestartInTheFilmLeavesItToTheGlasses() {
        takes();
        starts();
        restarts();
        assertThat(letsGo()).isEqualTo(SKIPPED);
        p.is(0, 3);
        assertThat(starts()).isEqualTo(SKIPPED);
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    @Test
    void withoutTheOptionAnAddOnGivesItBackIn3dToo() {
        option.option(false);
        starts();
        takes();
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    /** The add-ons ask for whatever is owed, and the option has gone off in the film. */
    @Test
    void theEndOfItsFilmPaysAlsoWhenTheOptionIsOffByThen() {
        starts();
        option.option(false);
        assertThat(letsGo()).isEqualTo(SKIPPED);
        p.is(0, 3);
        assertThat(ends()).isEqualTo(WRITTEN);
        p.is(1, 3);
        assertThat(starts()).isEqualTo(SKIPPED);                                   // the next film is without the option
        takes();
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
        ends();
        option.option(true);
        starts();
        option.option(false);
        p.format3d = 1;                                                            // over, and nobody has looked yet
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    /** The vendor has put it off in every picture for the user. */
    @Test
    void afterAResetNothingIsOwed() {
        takes();
        p.input = 1;
        takes();
        option.choseEverywhere();
        assertThat(option.owesAny()).isFalse();
        assertThat(letsGo()).isEqualTo(SKIPPED);
        p.is(0, 3);
        assertThat(shows(0, 9, 0)).isEqualTo(SKIPPED);
        p.is(0, 3);
    }

    /** The level is his value in every picture from then on. The switch that he sees beside it is the off of the add-on, or that of the vendor. */
    @Test
    void aLevelSetWhileTheSwitchIsLentIsHeldEverywhere() {
        option.choseLevel(dble);
        assertThat(kept.of("dble#1")).isNull();                                    // no value is held
        hold.option(true, option.held(dble));
        takes();
        p.now()[1] = 1;
        option.choseLevel(dble);
        assertThat(kept.of("dble#1")).isEqualTo(1);
        letsGo();
        p.is(1, 1);
        takes();
        p.input = 1;
        p.now()[0] = 0;
        option.choseLevel(dble);
        letsGo();
        p.is(1, 3);
        p.format3d = 2;
        p.now()[1] = 1;
        option.choseLevel(dble);                                                   // what he changes in 3D is for 3D
        assertThat(kept.of("dble#1")).isEqualTo(3);
        assertThat(kept.of("dble#0")).isEqualTo(1);
    }

    @Test
    void theLastWordOfTheUserIsWhatHeHasAfterTheAddOn() {
        takes();
        p.now()[0] = 1;                                                            // he switches it on against the add-on
        option.chose(dble);
        assertThat(option.owesAny()).isFalse();
        p.now()[0] = 0;                                                            // and off again
        option.chose(dble);
        assertThat(letsGo()).isEqualTo(SKIPPED);
        p.is(0, 3);
        p.now()[0] = 1;
        takes();
        p.input = 1;
        option.chose(dble);                                                        // another picture
        p.input = 0;
        p.now()[1] = 1;
        option.choseLevel(dble);
        p.levelWhenOff = 3;
        p.now()[1] = 3;
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 1);
        p.now()[1] = 3;
        option.choseLevel(dble);                                                   // nothing is owed, so nothing is kept
        assertThat(kept.of("dble_3d.0.p1")).isEqualTo(1);
    }

    /** The option writes its value at each new picture. While an add-on holds DBLE off that was a fight of two hands of Lumen. */
    @Test
    void theSameValueEverywhereWaitsForTheAddOn() throws Exception {
        PictureHold.Field held = option.held(dble);
        hold.option(true, held);
        takes();
        p.input = 1;
        p.now()[0] = 0;
        p.calls.clear();
        assertThat(hold.check(held)).isEqualTo(SKIPPED);
        p.called();
        letsGo();
        p.is(1, 3);
        takes();
        p.now()[0] = 0;
        option.chose(dble);
        hold.chose(option.chosen(dble));                                           // his choice counts everywhere also now
        assertThat(kept.of("dble#0")).isEqualTo(0);
        letsGo();
        p.is(0, 3);
    }

    @Test
    void anAddOnTakesNothingThatCouldNotComeBack() {
        p.takes = false;
        assertThat(takes()).isEqualTo(FAILED);
        assertThat(option.owesAny()).isFalse();
        p.takes = true;
        kept.refuses = "dble_3d.0";
        assertThat(takes()).isEqualTo(FAILED);
        p.is(1, 3);
        kept.refuses = null;
        assertThat(takes()).isEqualTo(WRITTEN);
        p.answers = false;
        assertThat(takes()).isEqualTo(FAILED);
        assertThat(letsGo()).isEqualTo(FAILED);
        p.answers = true;
        assertThat(option.owesAny()).isTrue();
        assertThat(letsGo()).isEqualTo(WRITTEN);
        p.is(1, 3);
    }

    @Test
    void aProjectorWithoutItHasNothingToGiveBack() {
        assertThat(option.lend(null)).isEqualTo(SKIPPED);
        assertThat(option.lent()).isTrue();
        assertThat(option.giveBack(null)).isEqualTo(SKIPPED);
        assertThat(option.lent()).isFalse();
    }

    // ------------------------------------------------------------------ the rainbow reduction
    /** One value for every picture, on the TITAN with a mode beside the switch. */
    @Test
    void theRainbowReductionHasAnOptionOfItsOwn() {
        Projector r = new Projector();
        PictureHold.Part sw = new PictureHold.Part(() -> r.read(0), v -> r.write(0, v), 0, 1), mode = new PictureHold.Part(() -> r.read(1), v -> r.write(1, v), 0, 1);
        r.now()[1] = 1;
        for (PictureHold.Part[] parts : new PictureHold.Part[][] {{sw}, {sw, mode}}) {
            ThreeDBlack.Setting rainbow = new ThreeDBlack.Setting(new PictureHold.Field("rainbow", () -> true, parts), () -> false);
            ThreeDBlack rbe = ThreeDBlack.antiRbe(kept);
            assertThat(rbe.on()).isFalse();
            assertThat(rbe.look(true, rainbow)).isEqualTo(SKIPPED);
            assertThat(rbe.option(true)).isTrue();
            assertThat(rbe.look(true, rainbow)).isEqualTo(WRITTEN);
            r.is(0, 1);
            assertThat(starts()).isEqualTo(WRITTEN);
            assertThat(ends()).isEqualTo(WRITTEN);                                 // each gives back its own
            p.is(1, 3);
            r.is(0, 1);
            assertThat(option.owesAny()).isFalse();
            r.input = 5;                                                           // the vendor has one value for all inputs
            r.now()[0] = 0;
            r.now()[1] = 1;
            assertThat(ThreeDBlack.antiRbe(kept).look(false, rainbow)).isEqualTo(WRITTEN);
            r.is(1, 1);
            assertThat(rbe.option(false)).isTrue();
            assertThat(option.on()).isTrue();
        }
        List<Long> later = new ArrayList<>();
        option.option(false);
        ThreeDBlack.antiRbe(kept).option(true);
        hold.screenOn(later::add);
        assertThat(later).isEmpty();                                               // its family looks by itself
        assertThat(ThreeDBlack.antiRbe(null).option(true)).isFalse();
    }
}
