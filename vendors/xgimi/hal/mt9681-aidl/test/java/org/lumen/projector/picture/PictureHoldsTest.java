// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.aipq.FormatIris;
import org.lumen.aipq.GameOriginalFrame;
import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.aipq.ThreeDOriginalFrame;
import org.lumen.menu.FeatureId;

/** Which options a model of the MT9681 family gets, in which picture they hold, and that the value of the user is the one that is held. */
public final class PictureHoldsTest {
    private static final int DOLBY = 2, HLG = 4, HDR10_PLUS = 5, VIVID = 6;

    private final Map<String, Integer> kept = new HashMap<>();
    private final PictureHold.Store store = new PictureHold.Store() {
        @Override public int get(String key, int none) { return kept.getOrDefault(key, none); }

        @Override public boolean put(String key, int value) { kept.put(key, value); return true; }
    };
    private int hdr = PictureHolds.SDR, contrast;
    private boolean mute;
    private final PictureHold.Field ai = PictureHolds.ai(() -> hdr, () -> {
        if (mute) throw new IllegalStateException("no answer");
        return contrast;
    }, v -> contrast = v);

    @BeforeEach
    void app() { PictureHolds.use(store); }

    @AfterEach
    void nothingHeld() {
        PictureHolds.offer(Set.of(), false);
        PictureHolds.use(null);
    }

    /** The option Same contrast and DBLE everywhere is on, and {@code value} is what the user chose. */
    private void holds(int value) {
        kept.put(PictureHold.OPTION, 1);
        contrast = value;
        PictureHolds.chose(ai);
    }

    private static Set<FeatureId> added(FeatureId... rows) {
        Set<FeatureId> had = rows.length == 0 ? Set.of() : EnumSet.copyOf(List.of(rows)), all = PictureHolds.withOption(had);
        assertThat(all).containsAtLeastElementsIn(had);
        all.removeAll(had);
        return all;
    }

    @Test
    void anOptionIsOfferedOnlyOverTheRowsThatItMoves() {
        for (FeatureId held : PictureHolds.HELD_ROWS) assertWithMessage("%s", held).that(added(held)).containsExactly(FeatureId.PICTURE_KEEP_CONTRAST);
        assertThat(added()).isEmpty();
        assertThat(added(FeatureId.PICTURE_3D)).isEmpty();
        assertThat(added(FeatureId.PICTURE_ANTI_RBE)).isEmpty();
        assertThat(added(FeatureId.PICTURE_IRIS)).containsExactly(FeatureId.PICTURE_IRIS_FORMAT);
        assertThat(added(FeatureId.PICTURE_3D, FeatureId.PICTURE_ANTI_RBE)).containsExactly(FeatureId.PICTURE_ANTI_RBE_OFF_3D);
        for (FeatureId black : new FeatureId[] {FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DB_SWITCH}) {
            assertWithMessage("%s", black).that(added(FeatureId.PICTURE_3D, black)).containsExactly(FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_DBLE_OFF_3D);
        }
    }

    @Test
    void theRowsAreThoseOfTheModel() {
        PictureHolds.offer(EnumSet.of(FeatureId.PICTURE_3D, FeatureId.PICTURE_AI_CONTRAST), false);
        assertThat(PictureHolds.rows()).containsExactly(FeatureId.PICTURE_3D, FeatureId.PICTURE_AI_CONTRAST);
        assertThat(PictureHolds.aiIfOffered(() -> hdr, () -> contrast, v -> { })).isNotNull();
        PictureHolds.offer(Set.of(), false);
        assertThat(PictureHolds.rows()).isEmpty();
        assertThat(PictureHolds.aiIfOffered(() -> hdr, () -> contrast, v -> { })).isNull();
    }

    /** Each option of the user is read from its own key, after a start of the app too. */
    @Test
    void everyOptionIsItsOwn() {
        for (String on : new String[] {PictureHold.OPTION, ThreeDBlack.OPTION, ThreeDBlack.RBE_OPTION, ThreeDOriginalFrame.OPTION, GameOriginalFrame.OPTION,
                FormatIris.OPTION}) {
            kept.clear();
            kept.put(on, 1);
            PictureHolds.use(store);
            assertWithMessage(on).that(PictureHolds.on()).isEqualTo(on.equals(PictureHold.OPTION));
            assertWithMessage(on).that(PictureHolds.hold().on()).isEqualTo(on.equals(PictureHold.OPTION));
            assertWithMessage(on).that(PictureHolds.threeD().on()).isEqualTo(on.equals(ThreeDBlack.OPTION));
            assertWithMessage(on).that(PictureHolds.rbe3d().on()).isEqualTo(on.equals(ThreeDBlack.RBE_OPTION));
            assertWithMessage(on).that(PictureHolds.frame3d().on()).isEqualTo(on.equals(ThreeDOriginalFrame.OPTION));
            assertWithMessage(on).that(PictureHolds.frameGame().on()).isEqualTo(on.equals(GameOriginalFrame.OPTION));
            assertWithMessage(on).that(PictureHolds.iris().on()).isEqualTo(on.equals(FormatIris.OPTION));
        }
    }

    /** Dolby Vision, HDR10+ and HLG have the contrast of the stock, also where DBLE is held in them. */
    @Test
    void theContrastIsHeldInSdrAndHdr10Only() {
        PictureHolds.offer(Set.of(), true);
        holds(1);
        for (int type : new int[] {PictureHolds.SDR, PictureHolds.HDR10, DOLBY, HLG, HDR10_PLUS, VIVID}) {
            boolean held = type == PictureHolds.SDR || type == PictureHolds.HDR10;
            hdr = type;
            contrast = 0;                                              // the vendor loaded another one
            assertWithMessage("type %s", type).that(PictureHolds.video(type)).isEqualTo(held);
            assertWithMessage("type %s", type).that(PictureHolds.after(ai)).isEqualTo(held ? PictureHold.WRITTEN : PictureHold.SKIPPED);
            assertWithMessage("type %s", type).that(contrast).isEqualTo(held ? 1 : 0);
        }
    }

    @Test
    void dbleIsHeldWhereTheVendorTakesIt() {
        for (boolean every : new boolean[] {false, true}) {
            PictureHolds.offer(Set.of(), every);
            for (int type : new int[] {PictureHolds.SDR, PictureHolds.HDR10}) assertWithMessage("type %s", type).that(PictureHolds.blackVideo(type)).isTrue();
            for (int type : new int[] {DOLBY, HLG, HDR10_PLUS}) assertWithMessage("type %s", type).that(PictureHolds.blackVideo(type)).isEqualTo(every);
            for (int type : new int[] {-1, 3, VIVID}) assertWithMessage("type %s", type).that(PictureHolds.blackVideo(type)).isFalse();
        }
    }

    @Test
    void theRowsStayInHdr10OnlyWithTheOption() {
        PictureHolds.offer(EnumSet.of(FeatureId.PICTURE_KEEP_CONTRAST), true);
        assertThat(PictureHolds.hdr10Shown(PictureHolds.HDR10)).isFalse();
        kept.put(PictureHold.OPTION, 1);
        assertThat(PictureHolds.hdr10Shown(PictureHolds.HDR10)).isTrue();
        assertThat(PictureHolds.hdr10Shown(PictureHolds.SDR)).isFalse();
        assertThat(PictureHolds.hdr10Shown(DOLBY)).isFalse();
        PictureHolds.offer(EnumSet.of(FeatureId.PICTURE_AI_CONTRAST), false);
        assertWithMessage("a model without the option").that(PictureHolds.hdr10Shown(PictureHolds.HDR10)).isFalse();
    }

    @Test
    void theOlderOptionsMoveOnceAndOnlyWhenOneWasOn() {
        assertThat(PictureHolds.moved(true, false, false)).isTrue();
        assertThat(PictureHolds.moved(false, true, false)).isTrue();
        assertThat(PictureHolds.moved(false, false, false)).isFalse();
        assertWithMessage("the user has set the new one").that(PictureHolds.moved(true, true, true)).isFalse();
    }

    /** What the user picks last is what comes back, and a vendor that does not answer changes nothing of it. */
    @Test
    void theLastChoiceOfTheUserIsHeld() {
        holds(1);
        holds(0);
        contrast = 1;
        mute = true;
        PictureHolds.chose(ai);
        assertThat(PictureHolds.after(ai)).isEqualTo(PictureHold.FAILED);
        mute = false;
        assertThat(PictureHolds.after(ai)).isEqualTo(PictureHold.WRITTEN);
        assertThat(contrast).isEqualTo(0);
        assertThat(PictureHolds.after(ai)).isEqualTo(PictureHold.SAME);
    }

    /** A model without the setting. */
    @Test
    void nothingIsHeldOfASettingThatIsNotThere() {
        kept.put(PictureHold.OPTION, 1);
        PictureHolds.chose(null);
        assertThat(PictureHolds.after(null)).isEqualTo(PictureHold.SKIPPED);
        assertThat(kept).containsExactly(PictureHold.OPTION, 1);
    }
}
