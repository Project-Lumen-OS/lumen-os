// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.picture.ModelTables;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The menu of the AIDL gmpf projectors on GmpfRules: which rows and game items a unit has by the switches of its stock, and what
 * their rows show on HDMI, off it and for a value that could not be read.
 */
public final class AidlStockTest {
    private final MenuProfile g0130 = ModelTables.menu("g0130");

    @BeforeEach
    void theZ9xHb() { ModelTables.use("g0130"); }

    /** A unit whose stock has all but these switches. */
    private static AidlStock without(String... off) { return new AidlStock(f -> !List.of(off).contains(f)); }

    private static Set<FeatureId> gone(String... off) {
        Set<FeatureId> all = EnumSet.copyOf(without().features());
        all.removeAll(without(off).features());
        return all;
    }

    /** The rows of the finished menu that the device serves. */
    private static List<FeatureId> served(MenuProfile p) {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : p.features()) if (!f.own()) out.add(f);
        return out;
    }

    @Test
    void everyRowOfTheMenuHasOneGate() {
        assertWithMessage("" + g0130.problems()).that(g0130.ok()).isTrue();
        List<FeatureId> gates = new ArrayList<>();
        for (Object[] g : AidlStock.GATES) gates.add((FeatureId) g[0]);
        assertThat(gates).containsNoDuplicates();
        assertThat(gates).containsExactlyElementsIn(served(g0130));
        assertThat(without().features()).containsExactlyElementsIn(gates);
        assertThat(without().features()).containsAtLeastElementsIn(served(ModelTables.menu("g0147")));
    }

    @Test
    void aUnitLosesWhatItsStockDoesNotHave() {
        assertThat(gone("BOOST", "COLOR_TEMP")).containsExactly(FeatureId.BOOST, FeatureId.PICTURE_COLOR_TEMP);
        assertThat(gone("OPTICAL_ZOOM")).containsExactly(FeatureId.ZOOM);
        assertThat(gone("EYE_PROTECTION")).containsExactly(FeatureId.EYE);
        assertThat(gone("AUTO_KEYSTONE")).containsExactly(FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_ON_POWER);
        assertThat(gone("CURTAIN_FIT")).containsExactly(FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_CURTAIN);
        assertThat(gone("HDMI")).containsExactly(FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.SOUND_EARC);
        assertThat(gone("GAME_MODE")).containsExactly(FeatureId.GAME_MODE, FeatureId.GAME_SPEED, FeatureId.GAME_ALLM);
        assertThat(gone("PICTURE")).containsExactly(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_PRO,
                FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL);
        for (Object[] g : AidlStock.GATES) assertThat(new AidlStock(f -> false).features().contains(g[0])).isEqualTo(g[1] == null);
    }

    /** A gate on the slider itself refused every step of it without a word once (Z9X HB). */
    @Test
    void aPictureSliderIsThereWithItsRow() {
        for (AidlStock unit : List.of(without(), without("PICTURE"))) {
            for (String item : g0130.items(FeatureId.PICTURE_PQ)) {
                assertThat(ProjectorFeatures.offers(unit.features(), FeatureId.pq(item))).isEqualTo(unit.features().contains(FeatureId.PICTURE_PQ));
            }
        }
    }

    @Test
    void theGameMenuHasTheItemsOfTheUnit() {
        assertThat(without().gameItems()).containsExactlyElementsIn(g0130.gameItems()).inOrder();
        assertThat(without("GAME_MODE").gameItems()).isEmpty();
        assertThat(without("GAME_BAR").gameItems()).isEmpty();
        assertThat(without("GAME_VRR").gameItems()).doesNotContain("vrr");
        assertThat(without("GAME_DARK_BOOST").gameItems()).doesNotContain("dark");
    }

    // ================================================================== what the rows show

    private static MenuState state(AidlStock unit, Snapshot in) {
        in.picture = GmpfRules.pictureNow(in.pictureMode, Set.of(51));
        return GmpfRules.state(unit, in, (name, args) -> name);
    }

    /** Everything answers; {@code source} is on the window. */
    private static Snapshot in(int source) {
        Snapshot in = new Snapshot();
        in.source = source;
        in.hdmiShown = false;
        in.hdr = 1;
        in.pictureMode = 1;
        in.lumensMode = 16;
        in.memc = 0;
        in.boost = false;
        in.hdmiRange = 0;
        in.edid = 1;
        in.aspect = 2;
        in.gameOption = 1;
        in.gameMode = 2;
        in.gameRuns = false;
        in.allm = true;
        in.earc = true;
        for (int i = 0; i < in.pq.length; i++) in.pq[i] = 50;
        in.elderColor = "off";
        in.antiRbe = false;
        return in;
    }

    @Test
    void theRowsOfAnHdmiInputAreHiddenOffHdmiWithTheReasonOnTheirPageAndTile() {
        FeatureId[] rows = {FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT, FeatureId.GAME_MODE, FeatureId.GAME_SPEED,
                FeatureId.GAME_ALLM};
        Snapshot apps = in(Snapshot.MEDIA);
        apps.storedGameMode = 1;
        MenuState off = state(without(), apps), on = state(without(), in(Snapshot.HDMI1));
        for (FeatureId f : rows) {
            assertWithMessage(f + " off HDMI").that(off.hidden(f)).isTrue();
            assertWithMessage(f + " on HDMI").that(on.hidden(f)).isFalse();
        }
        assertWithMessage("the last choice is no answer of the vendor").that(off.get(FeatureId.GAME_MODE)).isNull();
        assertThat(off.note(MenuSpec.GAME)).isEqualTo("panel_game_hdmi_only");
        assertThat(off.tile(MenuSpec.GAME)).isEqualTo("panel_tile_hdmi_only");
        assertThat(without().gamePage(apps).res).isEqualTo("panel_game_hdmi_only");
        assertThat(on.note(MenuSpec.GAME)).isNull();
        assertThat(on.tile(MenuSpec.GAME)).isEqualTo("lumen_m_panel_auto");
        assertThat(without().gamePage(in(Snapshot.HDMI1))).isNull();
    }

    @Test
    void theTileOfTheInputsNamesTheInputAndItsSignal() {
        assertThat(state(without(), in(Snapshot.MEDIA)).tile(FeatureId.INPUT.id)).isEqualTo("panel_src_android  \u00b7  HDR10");
        assertThat(state(without(), in(Snapshot.HDMI2)).tile(FeatureId.INPUT.id)).isEqualTo("panel_src_hdmi2  \u00b7  HDR10");
    }

    @Test
    void aRowWhoseGetterFailsIsHidden() {
        Snapshot in = in(Snapshot.HDMI1);
        in.memc = null;
        in.lumensMode = null;
        in.pq[1] = null;
        in.earc = null;
        in.antiRbe = null;
        MenuState st = state(without(), in);
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PQ_CONTRAST, FeatureId.SOUND_EARC,
                FeatureId.PICTURE_ANTI_RBE}) {
            assertWithMessage(f.id).that(st.hidden(f)).isTrue();
        }
        assertThat(st.hidden(FeatureId.PQ_BRIGHTNESS)).isFalse();
    }

    /** Speed and automatic switch are there with every game mode, the speeds of old builds show as the ones of the stock. */
    @Test
    void theRowsOfTheGameModeStayWithEveryMode() {
        for (int mode = 0; mode <= 2; mode++) {
            Snapshot in = in(Snapshot.HDMI1);
            in.gameMode = mode;
            in.gameOption = mode == 0 ? 0 : 3;
            MenuState st = state(without(), in);
            assertThat(st.get(FeatureId.GAME_MODE)).isEqualTo(List.of("off", "on", "auto").get(mode));
            assertThat(st.hidden(FeatureId.GAME_SPEED) || st.hidden(FeatureId.GAME_ALLM)).isFalse();
            assertThat(st.get(FeatureId.GAME_SPEED)).isEqualTo(mode == 0 ? "basic_hfr" : "top_speed_hfr");
        }
    }

    @Test
    void whatTheUnitDoesNotHaveIsNotInTheState() {
        MenuState st = state(without("BOOST", "GAME_MODE", "HDMI"), in(Snapshot.HDMI1));
        for (FeatureId f : new FeatureId[] {FeatureId.BOOST, FeatureId.GAME_MODE, FeatureId.HDMI_EDID, FeatureId.SOUND_LEVELING, FeatureId.PICTURE_3D}) {
            assertWithMessage(f.id).that(st.has(f) || st.hidden(f)).isFalse();
        }
        assertThat(st.tile(MenuSpec.GAME)).isNull();
    }

    @Test
    void bothResetsAskFirst() {
        Confirm one = without().question(FeatureId.PICTURE_RESET, null), all = without().question(FeatureId.PICTURE_RESET_ALL, null);
        assertThat(one.message).isEqualTo("panel_picture_reset_msg_hb");
        assertThat(all.message).isEqualTo("lumen_m_picture_reset_all_msg");
        assertThat(without().question(FeatureId.PICTURE_MODE, "performance")).isNull();
    }
}
