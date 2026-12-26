// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.tv.FakeTv;
import org.lumen.jmgo.tv.TvKey;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ResultKind;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The picture rows of the KD11CN over the TV service of its chip: the names of its numbers, and what the stock has in which picture mode. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoPictureTest {
    private static final int PERFORMANCE = 4, DOLBY_BRIGHT = 5, DOLBY_VIVID = 13, OFFICE = 8, SOFT = 17;

    private final FakeTv tv = new FakeTv();
    private final JmgoPicture picture = new JmgoPicture(tv.picture());

    @Before public void theModesOfTheModel() {
        Model model = Model.of("kd11cn");
        PictureModes.load(() -> Files.newInputStream(model.asset(PictureModes.ASSET)));
    }

    private String said(FeatureId f, TvKey key, int number) {
        tv.with(key, number);
        return picture.read().get(f);
    }

    @Test public void theNumbersOfTheServiceHaveTheNamesOfTheStock() {
        String[] levels = {"off", "low", "medium", "high"};
        for (int i = 0; i < levels.length; i++) {
            assertThat(said(FeatureId.PICTURE_MEMC, TvKey.MOTION, i)).isEqualTo(levels[i]);
            assertThat(said(FeatureId.PICTURE_NOISE, TvKey.NOISE, i)).isEqualTo(levels[i]);
            assertThat(said(FeatureId.PICTURE_LOCAL_CONTRAST, TvKey.LOCAL_CONTRAST, i)).isEqualTo(levels[i]);
            assertThat(said(FeatureId.PICTURE_DYNAMIC_CONTRAST, TvKey.DYNAMIC_CONTRAST, i)).isEqualTo(levels[i]);
            assertThat(said(FeatureId.PICTURE_AI_CONTRAST, TvKey.AI_CONTRAST, i)).isEqualTo(levels[i]);
            assertThat(said(FeatureId.PICTURE_SUPER_RES, TvKey.SUPER_RES, i)).isEqualTo(i == 2 ? "on" : "off");
        }
        String[] gamma = {"low", "medium", "high"}, tones = {"custom", "cool", "standard", "warm"};
        for (int i = 0; i < gamma.length; i++) assertThat(said(FeatureId.PICTURE_GAMMA_INDEX, TvKey.GAMMA, i + 1)).isEqualTo(gamma[i]);
        for (int i = 0; i < tones.length; i++) assertThat(said(FeatureId.PICTURE_COLOR_TEMP, TvKey.COLOR_TEMP, i)).isEqualTo(tones[i]);
        int[] spaces = {0, 1, 3, 6, 7};
        String[] names = {"auto", "native", "srgb", "p3", "bt709"};
        for (int i = 0; i < spaces.length; i++) assertThat(said(FeatureId.PICTURE_GAMUT, TvKey.GAMUT, spaces[i])).isEqualTo(names[i]);
        assertThat(said(FeatureId.PICTURE_HDR_AUTO, TvKey.HDR, 1)).isEqualTo("on");
        assertThat(said(FeatureId.PICTURE_HDR_AUTO, TvKey.HDR, 0)).isEqualTo("off");
    }

    /** A value that no option has is there and is another one, not nothing. */
    @Test public void aNumberThatNobodyKnowsIsSomethingElse() {
        assertThat(said(FeatureId.PICTURE_GAMMA_INDEX, TvKey.GAMMA, 9)).isEqualTo("other");
        assertThat(said(FeatureId.PICTURE_MEMC, TvKey.MOTION, 255)).isEqualTo("other");
        assertThat(said(FeatureId.PICTURE_MODE, TvKey.PICTURE_MODE, 11)).isEqualTo("other");
        assertThat(said(FeatureId.PICTURE_MODE, TvKey.PICTURE_MODE, PERFORMANCE)).isEqualTo("performance");
    }

    @Test public void aRowThatWasNotReadIsNotShownAndTheOthersAre() {
        tv.silent = TvKey.NOISE;
        MenuState now = picture.read();
        assertThat(now.hidden(FeatureId.PICTURE_NOISE)).isTrue();
        assertThat(now.hidden(FeatureId.PICTURE_MEMC)).isFalse();
    }

    @Test public void eachOptionIsOneNumber() {
        assertThat(picture.set(FeatureId.PICTURE_GAMUT, "p3")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_GAMMA_INDEX, "high")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_COLOR_TEMP, "warm")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_HDR_AUTO, "on")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PQ_SHARPNESS, "20")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_AI_CONTRAST, "high")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_DYNAMIC_CONTRAST, "low")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_SUPER_RES, "on")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_SUPER_RES, "off")).isEqualTo(ResultKind.DONE);
        assertThat(tv.writes).containsExactly("GAMUT 6", "GAMMA 3", "COLOR_TEMP 3", "HDR 1", "SHARPNESS 20", "AI_CONTRAST 3", "DYNAMIC_CONTRAST 1", "SUPER_RES 2", "SUPER_RES 0").inOrder();
    }

    @Test public void theColourOfThePageDecidesWhereItsTwoSlidersGo() {
        assertThat(picture.set(FeatureId.PICTURE_CC_COLOR, "skin")).isEqualTo(ResultKind.DONE);
        assertThat(tv.writes).isEmpty();
        assertThat(picture.set(FeatureId.PICTURE_CC_HUE, "40")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_CC_SATURATION, "60")).isEqualTo(ResultKind.DONE);
        assertThat(tv.writes).containsExactly("HUE_SKIN 40", "SATURATION_SKIN 60").inOrder();
        assertThat(picture.read().number(FeatureId.PICTURE_CC_HUE)).isEqualTo(40);
        assertThat(picture.set(FeatureId.PICTURE_CC_COLOR, "purple")).isEqualTo(ResultKind.FAILED);
        assertThat(picture.set(FeatureId.PICTURE_CC_COLOR, "red")).isEqualTo(ResultKind.DONE);
        assertThat(picture.read().number(FeatureId.PICTURE_CC_HUE)).isEqualTo(50);
    }

    /** Office shows a computer as it is: the stock closes five of its rows, and a write from elsewhere is refused too. */
    @Test public void officeHasFiveRowsLess() {
        FeatureId[] closed = {FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_MEMC};
        MenuState now = picture.read();
        for (FeatureId f : closed) assertWithMessage("%s", f).that(now.hidden(f)).isFalse();
        tv.with(TvKey.PICTURE_MODE, OFFICE);
        now = picture.read();
        for (FeatureId f : closed) {
            assertWithMessage("%s", f).that(now.hidden(f)).isTrue();
            assertWithMessage("%s", f).that(picture.set(f, f == FeatureId.PQ_SHARPNESS ? "5" : "low")).isEqualTo(ResultKind.REFUSED);
        }
        for (FeatureId f : new FeatureId[] {FeatureId.PQ_CONTRAST, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_SUPER_RES}) assertWithMessage("%s", f).that(now.hidden(f)).isFalse();
        assertThat(tv.writes).isEmpty();
    }

    /** The stock changes no mode of Dolby Vision into another one or back, whoever asks. */
    @Test public void dolbyVisionHasItsOwnModesAndItsOwnRows() {
        MenuState now = picture.read();
        assertThat(now.options(FeatureId.PICTURE_MODE)).containsExactly("gorgeous", "standard", "cinema", "movie", "soft", "office").inOrder();
        assertThat(now.hidden(FeatureId.PICTURE_DV_SCREEN)).isTrue();
        assertThat(picture.set(FeatureId.PICTURE_MODE, "dv_dark")).isEqualTo(ResultKind.REFUSED);
        assertThat(picture.set(FeatureId.PICTURE_DV_SCREEN_SIZE, "120")).isEqualTo(ResultKind.REFUSED);
        for (int mode : new int[] {DOLBY_BRIGHT, DOLBY_VIVID}) {
            tv.with(TvKey.PICTURE_MODE, mode);
            now = picture.read();
            assertThat(now.options(FeatureId.PICTURE_MODE)).containsExactly("dv_bright", "dv_dark").inOrder();
            for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_SETTINGS}) assertThat(now.hidden(f)).isFalse();
            for (FeatureId f : new FeatureId[] {FeatureId.PQ_CONTRAST, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_CC, FeatureId.PICTURE_RESET,
                    FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_SUPER_RES}) assertThat(now.hidden(f)).isTrue();
            assertThat(picture.set(FeatureId.PICTURE_MODE, "movie")).isEqualTo(ResultKind.REFUSED);
            assertThat(picture.reset()).isEqualTo(ResultKind.REFUSED);
        }
        assertThat(tv.writes).isEmpty();
        assertThat(picture.set(FeatureId.PICTURE_MODE, "dv_dark")).isEqualTo(ResultKind.DONE);
    }

    /** The stock sends size and gain together: the other one is what the projector has, or the stock's when that is none. */
    @Test public void theScreenOfDolbyVisionKeepsTheOtherNumber() {
        tv.with(TvKey.PICTURE_MODE, DOLBY_BRIGHT).with(TvKey.DOLBY_SIZE, 150).with(TvKey.DOLBY_GAIN, 0);
        assertThat(picture.set(FeatureId.PICTURE_DV_SCREEN_SIZE, "120")).isEqualTo(ResultKind.DONE);
        assertThat(picture.set(FeatureId.PICTURE_DV_SCREEN_GAIN, "15")).isEqualTo(ResultKind.DONE);
        assertThat(tv.writes).containsExactly("DOLBY_SIZE 120", "DOLBY_GAIN 8", "DOLBY_SIZE 120", "DOLBY_GAIN 15").inOrder();
    }

    /** The bright mode of the stock is left as it is found, but for another mode. */
    @Test public void aModeThatLumenDoesNotOfferIsNotReset() {
        tv.with(TvKey.PICTURE_MODE, PERFORMANCE);
        assertThat(picture.read().hidden(FeatureId.PICTURE_RESET)).isTrue();
        assertThat(picture.reset()).isEqualTo(ResultKind.REFUSED);
        assertThat(tv.writes).isEmpty();
        assertThat(picture.set(FeatureId.PICTURE_MODE, "soft")).isEqualTo(ResultKind.DONE);
        assertThat(tv.has(TvKey.PICTURE_MODE)).isEqualTo(SOFT);
        assertThat(picture.reset()).isEqualTo(ResultKind.DONE);
    }
}
