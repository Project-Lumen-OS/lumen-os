// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.projector.game.PictureResets.Part;
import org.lumen.projector.panel.StockSteps;

/** What a reset leaves behind on every family that has ResetPictureToDefault, over a vendor that does what theirs do. */
public final class PictureResetsTest {
    private static final Map<String, GameSteps> FAMILIES = Map.of("MT9681", Mt9681GameSteps.steps(), "Z9X, RS 20 and T10", StockSteps.hidl(), "Z9X HB", StockSteps.aidl());
    private static final List<Part> WITH_THE_BLACK = List.of(Part.PROFESSIONAL, Part.MODE, Part.ALL);
    private static final int RPG = 2;
    private GameVendor.Lane lane;
    private GameVendor vendor;

    private GameWrites on(String family, boolean game) {
        lane = new GameVendor.Lane();
        vendor = new GameVendor(lane);
        vendor.runs = game;
        return new GameWrites(lane, FAMILIES.get(family), GameVendor::styles);
    }

    private static int from(Part p) { return p == Part.WHITE || p == Part.PROFESSIONAL ? PictureValues.WHITE : p == Part.POINTS || p == Part.COLORS ? PictureValues.SINGLES : 0; }

    private static int to(Part p) { return p == Part.BASIC ? PictureValues.WHITE : PictureValues.SINGLES; }

    private void reset(Part p, GameWrites w) {
        try {
            assertThat(PictureResets.run(p, vendor, w, () -> vendor.picture.reset(from(p), to(p), vendor.runs))).isTrue();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        lane.run(5_000);
    }

    /** The vendor turns it off and puts its level to low with every reset, also with the one of the sliders or of one page of colours. */
    @Test
    void theDynamicBlackStaysUnlessItsOwnSettingsAreReset() {
        for (String f : FAMILIES.keySet()) for (Part p : Part.values()) for (boolean game : new boolean[] {false, true}) {
            GameWrites w = on(f, game);
            reset(p, w);
            assertWithMessage(f + " " + p + ", a game: " + game).that(vendor.picture.black).isEqualTo(WITH_THE_BLACK.contains(p) ? new int[] {0, 1} : new int[] {1, 3});
            assertWithMessage(f + " " + p + ": the HDR screen").that(vendor.picture.hdrScreen).isTrue();
            List<String> settled = !WITH_THE_BLACK.contains(p) ? List.of() : List.of(p == Part.ALL ? "everywhere" : "on screen");
            assertWithMessage(f + " " + p + ": what an option or an add-on owes of it").that(vendor.picture.settled).isEqualTo(settled);
        }
    }

    @Test
    void whatIsOwedStaysWhenTheVendorSaysNo() throws Exception {
        GameWrites w = on("Z9X HB", false);
        assertThat(PictureResets.run(Part.ALL, vendor, w, () -> false)).isFalse();
        assertThat(vendor.picture.settled).isEmpty();
    }

    @Test
    void theDynamicBlackComesBackAlsoWhenTheVendorSaysNo() throws Exception {
        GameWrites w = on("Z9X HB", false);
        assertThat(PictureResets.run(Part.WHITE, vendor, w, () -> !vendor.picture.reset(0, 0, false))).isFalse();
        assertThat(vendor.picture.black).isEqualTo(new int[] {1, 3});
        assertThat(vendor.picture.hdrScreen).isFalse();
        assertThrows(IllegalStateException.class, () -> PictureResets.run(Part.WHITE, vendor, w, () -> {
            vendor.picture.reset(0, 0, false);
            throw new IllegalStateException("no answer");
        }));
        assertThat(vendor.picture.black).isEqualTo(new int[] {1, 3});
        vendor.picture.black = null;
        reset(Part.WHITE, w);
        assertWithMessage("a projector without it").that(vendor.picture.black).isNull();
    }

    @Test
    void outsideOfAGameTheVendorLoadsTheDefaultsItself() {
        for (String f : FAMILIES.keySet()) for (Part p : Part.values()) {
            GameWrites w = on(f, false);
            reset(p, w);
            assertWithMessage(f + " " + p).that(vendor.picture.calls()).containsExactly("reset");
            assertThat(vendor.writes()).isEmpty();
        }
    }

    /** In a game it stores them only. The style that the user has chosen is the default of what it has. */
    @Test
    void inAGameTheResetIsOnTheScreenAtOnce() {
        for (String f : FAMILIES.keySet()) for (Part p : Part.values()) {
            GameWrites w = on(f, true);
            vendor.has.put("pic", RPG);
            vendor.picture.last = RPG;
            java.util.Arrays.fill(vendor.picture.kept, 70);
            vendor.picture.load();
            reset(p, w);
            for (int i = 0; i < PictureValues.SINGLES; i++) {
                int want = i >= from(p) && i < to(p) ? GameVendor.STYLES[RPG][i] : 70;
                assertWithMessage(f + " " + p + ", row " + i).that(vendor.picture.kept[i]).isEqualTo(want);
                assertWithMessage(f + " " + p + ", picture " + i).that(vendor.picture.screen[i]).isEqualTo(want);
            }
        }
    }

    @Test
    void inAGameEveryValueOfAPageGoesOutOnceMore() {
        for (String f : FAMILIES.keySet()) {
            GameWrites w = on(f, true);
            vendor.picture.points.put(5, new int[] {40, 41, 42});
            vendor.picture.points.put(100, new int[] {40, 141, 42});
            vendor.picture.colors.put(1, null);
            reset(Part.POINTS, w);
            assertWithMessage(f + ": what is no value of a slider is left out").that(vendor.picture.calls()).containsExactly("reset", "5%=40,41,42").inOrder();
            reset(Part.COLORS, w);
            assertWithMessage(f).that(vendor.picture.calls()).containsExactly("reset", "colours 0=[50, 50, 50, 50, 50, 50, 50]", "colours 2=[50, 50, 50, 50, 50, 50, 50]").inOrder();
            assertWithMessage(f + ": no style for a page").that(vendor.writes()).isEmpty();
        }
    }

    /** VRR is none of the picture: sent again, it could take the HDMI picture away. */
    @Test
    void theStyleLeadsAgainAfterAResetOfThePictureMode() {
        for (String f : FAMILIES.keySet()) {
            GameWrites w = on(f, true);
            vendor.has.put("pic", RPG);
            reset(Part.MODE, w);
            assertWithMessage(f).that(vendor.writes()).containsExactly("pic=2", "contrast=0").inOrder();
        }
    }

    @Test
    void anUnknownStyleLeavesTheDefaultsOfTheVendor() {
        GameWrites w = on("MT9681", true);
        vendor.silent.add("pic");
        vendor.picture.kept[PictureValues.WHITE] = 20;
        vendor.picture.load();
        reset(Part.WHITE, w);
        assertThat(vendor.picture.screen).isEqualTo(vendor.picture.defaults);
    }

    /** The user's own values of the game picture led over the style. They are gone with the reset, and so is their lead. */
    @Test
    void aResetGivesTheLeadBackToTheStyle() {
        Map<String, Integer> own = new java.util.HashMap<>();
        GamePicture.installOwn(new GamePicture.Store() {
            @Override public int get(String key) { return own.getOrDefault(key, GamePicture.NONE); }
            @Override public void put(String key, int value) { own.put(key, value); }
            @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(own.keySet()); }
        });
        try {
            GameWrites w = on("MT9681", true);
            GamePicture.edited(1, GameHdr.HDR10, false);
            assertThat(GamePicture.styleMay(1, vendor::hdrType)).isFalse();
            reset(Part.WHITE, w);
            assertWithMessage("one page").that(GamePicture.styleMay(1, vendor::hdrType)).isFalse();
            reset(Part.MODE, w);
            assertThat(GamePicture.styleMay(1, vendor::hdrType)).isTrue();
        } finally {
            GamePicture.installOwn(null);
        }
    }

    /** A report of a user is read by these lines. */
    @Test
    void theLogTellsOfTheStyleAndOfWhatDidNotWork() {
        GameWrites w = on("MT9681", true);
        vendor.has.put("pic", RPG);
        reset(Part.MODE, w);
        assertThat(lane.log()).containsExactly("HDMI 1 game picture style after a reset: sent pic | game mode [0, 0, 0], style 2");
        vendor.picture.noWhite = true;
        vendor.silent.add("pic");
        reset(Part.WHITE, w);
        assertThat(lane.log().get(0)).isEqualTo("value 4 after a reset: java.lang.IllegalStateException: no such row on this model");
    }
}
