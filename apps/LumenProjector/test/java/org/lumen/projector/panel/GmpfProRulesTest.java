// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.picture.ModelTables;

import java.util.List;
import java.util.Set;

/** The professional picture settings of the gmpf projectors: which rows a signal and a picture mode have, and what they show. */
public final class GmpfProRulesTest {
    private static final GmpfStock Z9X = HidlStock.STOCK, HB = new AidlStock(f -> true);
    private static final int SDR = 0, HDR10 = 1, DOLBY = 2, HLG = 4;

    @BeforeEach
    void aModel() { ModelTables.use("g0082"); }

    /** Standard on the first HDMI input, everything answered. */
    private static Snapshot in(int hdr) {
        Snapshot in = new Snapshot();
        in.source = Snapshot.HDMI1;
        in.hdr = hdr;
        in.pictureMode = 1;
        in.professional = true;
        in.canHoldContrast = true;
        in.put(FeatureId.PICTURE_NATIVE_FPS, false);
        in.put(FeatureId.PICTURE_GAMUT, 2);
        in.put(FeatureId.PICTURE_GAMMA, 10);
        in.put(FeatureId.PICTURE_LOCAL_CONTRAST, 3);
        in.put(FeatureId.PICTURE_NOISE, 4);
        for (FeatureId f : List.of(FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_DYNAMIC_BLACK)) in.put(f, true);
        for (FeatureId f : GmpfTables.GAINS) in.put(f, 50 + GmpfTables.GAINS.indexOf(f));
        for (FeatureId f : GmpfTables.CORRECTION) in.put(f, new int[] {10, 11, 12, 13, 14, 15, 16});
        in.put(FeatureId.PICTURE_WB11, new int[] {40, 1, 2, 3});
        return in;
    }

    private static MenuState state(GmpfStock stock, Snapshot in) {
        in.picture = GmpfRules.pictureNow(in.pictureMode, Set.of(), null);
        return GmpfRules.state(stock, in, (name, args) -> name, Set.of());
    }

    @Test
    void everyValueHasItsRow() {
        Snapshot in = in(SDR);
        in.color = 6;
        MenuState st = state(Z9X, in);
        assertThat(st.get(FeatureId.PICTURE_GAMUT)).isEqualTo("p3");
        assertThat(st.get(FeatureId.PICTURE_GAMMA)).isEqualTo("bt1886");
        assertThat(st.get(FeatureId.PICTURE_LOCAL_CONTRAST)).isEqualTo("high");
        assertThat(st.get(FeatureId.PICTURE_NOISE)).isEqualTo("auto");
        assertThat(st.get(FeatureId.PICTURE_WB2_RED_GAIN)).isEqualTo("50");
        assertThat(st.get(FeatureId.PICTURE_WB2_BLUE_OFFSET)).isEqualTo("55");
        assertThat(st.get(FeatureId.PICTURE_WB11_LEVEL)).isEqualTo("40");
        assertThat(st.get(FeatureId.PICTURE_WB11_BLUE)).isEqualTo("3");
        assertThat(st.get(FeatureId.PICTURE_CC_COLOR)).isEqualTo("skin");
        assertThat(st.get(FeatureId.PICTURE_CC_LIGHTNESS)).isEqualTo("16");
        assertThat(st.get(FeatureId.PICTURE_KEEP_CONTRAST)).isEqualTo("off");
        assertThat(st.get(FeatureId.PICTURE_NATIVE_FPS)).isEqualTo("off");
        assertWithMessage("no original frame rate in the HB tree").that(state(HB, in(SDR)).has(FeatureId.PICTURE_NATIVE_FPS)).isFalse();
    }

    @Test
    void theHbHidesUnderHdrWhatItsStockHides() {
        FeatureId[] sdrOnly = {FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST};
        for (FeatureId f : sdrOnly) {
            assertWithMessage(f + " SDR").that(state(HB, in(SDR)).hidden(f)).isFalse();
            for (int hdr : new int[] {HDR10, DOLBY, HLG}) {
                assertWithMessage(f + " HB " + hdr).that(state(HB, in(hdr)).hidden(f)).isTrue();
                assertWithMessage(f + " Z9X " + hdr).that(state(Z9X, in(hdr)).hidden(f)).isFalse();
            }
        }
        // with Same contrast on, its two rows stay under HDR10: the one value is set there too
        for (int hdr : new int[] {HDR10, DOLBY}) {
            Snapshot in = in(hdr);
            in.holdsContrast = true;
            MenuState st = state(HB, in);
            assertThat(st.hidden(FeatureId.PICTURE_LOCAL_CONTRAST)).isEqualTo(hdr != HDR10);
            assertThat(st.hidden(FeatureId.PICTURE_DYNAMIC_CONTRAST)).isEqualTo(hdr != HDR10);
            assertThat(st.hidden(FeatureId.PICTURE_COLOR_OPT)).isTrue();
        }
    }

    @Test
    void toneMappingIsForHdr10Only() {
        for (GmpfStock stock : List.of(Z9X, HB)) for (int hdr : new int[] {SDR, HDR10, DOLBY, HLG}) {
            assertWithMessage("signal " + hdr).that(state(stock, in(hdr)).hidden(FeatureId.PICTURE_HDR_MAPPING)).isEqualTo(hdr != HDR10);
        }
    }

    private static MenuState gamma(GmpfStock stock, int hdr, Integer gamma) {
        Snapshot in = in(hdr);
        in.put(FeatureId.PICTURE_GAMMA, gamma);
        return state(stock, in);
    }

    @Test
    void theCurvesFollowTheSignal() {
        assertThat(gamma(Z9X, SDR, 10).options(FeatureId.PICTURE_GAMMA)).containsExactly("bt1886", "manual").inOrder();
        assertThat(gamma(Z9X, HDR10, 11).options(FeatureId.PICTURE_GAMMA)).containsExactly("st2084", "manual").inOrder();
        assertThat(gamma(Z9X, HLG, 12).options(FeatureId.PICTURE_GAMMA)).containsExactly("hlg", "manual").inOrder();
        assertThat(gamma(HB, HLG, 12).options(FeatureId.PICTURE_GAMMA)).containsExactly("hlg", "st2084", "manual").inOrder();
        // a curve of another signal stays on the list while it is set
        assertThat(gamma(Z9X, HDR10, 10).options(FeatureId.PICTURE_GAMMA)).containsExactly("bt1886", "st2084", "manual").inOrder();
        assertThat(gamma(Z9X, HDR10, 10).get(FeatureId.PICTURE_GAMMA)).isEqualTo("bt1886");
    }

    @Test
    void aGammaThatIsANumberIsManual() {
        for (int i = 0; i <= 8; i++) {
            MenuState st = gamma(Z9X, SDR, i);
            assertThat(st.get(FeatureId.PICTURE_GAMMA)).isEqualTo("manual");
            assertThat(st.get(FeatureId.PICTURE_GAMMA_INDEX)).isEqualTo("g" + (18 + i) / 10 + "_" + (18 + i) % 10);
            assertThat(st.hidden(FeatureId.PICTURE_GAMMA_INDEX)).isFalse();
        }
        assertThat(gamma(Z9X, SDR, 10).hidden(FeatureId.PICTURE_GAMMA_INDEX)).isTrue();
        assertWithMessage("a curve without a name").that(gamma(Z9X, SDR, 14).get(FeatureId.PICTURE_GAMMA)).isEqualTo("other");
        assertThat(gamma(Z9X, SDR, 9).hidden(FeatureId.PICTURE_GAMMA)).isTrue();
        assertThat(gamma(Z9X, SDR, null).hidden(FeatureId.PICTURE_GAMMA)).isTrue();
    }

    @Test
    void theColourSpaceOfTheHbIsAwayInAi() {
        for (int scene = 10; scene <= 17; scene++) {
            Snapshot in = in(SDR);
            in.pictureMode = scene;
            assertWithMessage("HB, scene " + scene).that(state(HB, in).hidden(FeatureId.PICTURE_GAMUT)).isTrue();
            assertWithMessage("Z9X, scene " + scene).that(state(Z9X, in).hidden(FeatureId.PICTURE_GAMUT)).isFalse();
        }
        Snapshot unlisted = in(SDR);
        unlisted.put(FeatureId.PICTURE_GAMUT, 6);
        assertWithMessage("the list stays open").that(state(HB, unlisted).get(FeatureId.PICTURE_GAMUT)).isEmpty();
    }

    @Test
    void aFailedReadHidesItsRowOrItsPage() {
        Snapshot in = in(SDR);
        for (FeatureId f : GmpfTables.GAINS) if (f != FeatureId.PICTURE_WB2_BLUE_GAIN) in.put(f, null);
        for (FeatureId f : List.of(FeatureId.PICTURE_WB11, FeatureId.PICTURE_CC_LIGHTNESS, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_DYNAMIC_BLACK)) in.put(f, null);
        in.canHoldContrast = false;
        MenuState st = state(HB, in);
        assertThat(st.hidden(FeatureId.PICTURE_WB2)).isFalse();
        assertThat(st.hidden(FeatureId.PICTURE_WB2_RED_GAIN)).isTrue();
        assertThat(st.hidden(FeatureId.PICTURE_WB2_BLUE_GAIN)).isFalse();
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_WB11, FeatureId.PICTURE_CC, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_DYNAMIC_BLACK,
                FeatureId.PICTURE_KEEP_CONTRAST}) {
            assertWithMessage(f.id).that(st.hidden(f)).isTrue();
        }
        in.put(FeatureId.PICTURE_WB2_BLUE_GAIN, null);
        assertThat(state(HB, in).hidden(FeatureId.PICTURE_WB2)).isTrue();
    }

    /** What the vendor said is not told apart from nothing: an unread page has no rows, a dead vendor hides nothing. */
    @Test
    void withoutAReadThereIsNoValue() {
        Snapshot closed = in(SDR), dead = new Snapshot();
        closed.professional = closed.canHoldContrast = false;
        closed.values().clear();
        dead.failed = true;
        for (FeatureId f : MenuSpec.of(ModelTables.menu("g0130")).pageRowsOf(FeatureId.PICTURE_PRO)) {
            if (f == FeatureId.PICTURE_WB || f == FeatureId.PICTURE_PRO_RESET) continue;
            assertWithMessage(f + " closed").that(state(HB, closed).hidden(f)).isTrue();
            assertWithMessage(f + " dead").that(state(HB, dead).hidden(f)).isFalse();
            assertWithMessage(f + " dead").that(state(HB, dead).has(f)).isFalse();
        }
    }

    /** AI and Performance close the page with all its rows, a game only the noise reduction. */
    @Test
    void everyRowClosesWithItsPage() {
        for (GmpfStock stock : List.of(Z9X, HB)) {
            MenuSpec spec = MenuSpec.of(ModelTables.menu(stock == HB ? "g0130" : "g0082"));
            for (FeatureId f : spec.pageRowsOf(FeatureId.PICTURE_PRO)) {
                Snapshot in = in(SDR);
                in.pictureMode = PictureSettingsRule.MODE_AI;
                assertWithMessage(f + " in AI").that(GmpfRules.page(stock, f, in).res).isEqualTo(PictureSettingsRule.NOTE_AI);
                in.pictureMode = 1;
                assertWithMessage(f.id).that(GmpfRules.page(stock, f, in)).isNull();
                in.gameRuns = true;
                Note game = GmpfRules.page(stock, f, in);
                assertWithMessage(f + " in a game").that(game == null ? null : game.res).isEqualTo(f == FeatureId.PICTURE_NOISE ? PictureSettingsRule.NOTE_GAME : null);
            }
        }
    }

    @Test
    void theWhiteBalanceOfTheHbSaysWhoseItIs() {
        assertThat(state(HB, in(HDR10)).note(FeatureId.PICTURE_WB)).isEqualTo("HDMI 1  lumen_m_fmt_hdr10");
        Snapshot apps = in(SDR);
        apps.source = Snapshot.MEDIA;
        assertThat(state(HB, apps).note(FeatureId.PICTURE_WB)).isEqualTo("pro_src_media_hb  lumen_m_fmt_sdr");
        assertThat(state(Z9X, in(HDR10)).note(FeatureId.PICTURE_WB)).isNull();
    }

    @Test
    void theResetAsksFirst() {
        for (GmpfStock stock : List.of(Z9X, HB)) {
            assertThat(stock.question(FeatureId.PICTURE_PRO_RESET, null).message).isEqualTo("lumen_m_pro_reset_msg");
        }
        assertThat(HB.question(FeatureId.PICTURE_WB2_RESET, null)).isNull();
    }
}
