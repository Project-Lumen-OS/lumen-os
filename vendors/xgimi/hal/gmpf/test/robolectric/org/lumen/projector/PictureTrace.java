// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Test;
import org.lumen.aipq.StyleTable;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.GmpfFamily.Get;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.panel.GameDoors;
import org.lumen.projector.panel.GameMenuIo;
import org.robolectric.util.ReflectionHelpers;

/**
 * What the resets and the styles of the game picture leave behind on every model of a gmpf family, from the menu to the calls of its real clients
 * (PictureResetsTest and GameStylesTest have the rules). The vendor turns its dynamic black off with every reset.
 */
public abstract class PictureTrace extends MenuSession {
    /** The settings that the dynamic black belongs to. */
    private static final Set<FeatureId> WITH_THE_BLACK = Set.of(FeatureId.PICTURE_PRO_RESET, FeatureId.PICTURE_RESET_ALL);
    private static final FeatureId[] RESETS = {FeatureId.PICTURE_RESET, FeatureId.PICTURE_PRO_RESET, FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_WB2_RESET,
            FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC_RESET};
    private static final int RPG = 2;
    private static final int[] RPG_VALUES = {50, 50, 50, 30, 50, 36, 34, 50, 50, 50};

    private final String adapter;
    private ProjectorFeatures menu;

    PictureTrace(GmpfFamily family, String adapter) {
        super(family);
        this.adapter = adapter;
    }

    /** True where the reset of one picture mode takes the professional settings along. */
    protected abstract boolean oneReset();

    @After public final void noTable() {
        ReflectionHelpers.setStaticField(StyleTable.class, "sTable", null);
        ReflectionHelpers.setStaticField(StyleTable.class, "sModel", null);
        ReflectionHelpers.setStaticField(GmpfGame.class, "sWrites", null);
    }

    private void everyModel(Consumer<String> test) throws Exception {
        for (Object[] m : Model.on(adapter)) {
            ReflectionHelpers.setStaticField(GmpfGame.class, "sWrites", null);
            start((String) m[0]);
            test.accept((String) m[0]);
            leave();
        }
    }

    private void evening(Runnable answers) {
        fresh(() -> {
            family.keepsAll();
            answers.run();
        });
        Consumer<String> keeps = Vendor.effect;
        Vendor.effect = call -> {
            keeps.accept(call);
            if (call.startsWith(family.call(Get.RESET) + "(")) answer(Get.DARK, 0);
        };
        menu = Family.menu().features(app);
        settled();
    }

    private MenuState read() {
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settled();
        return out[0];
    }

    private MenuState reset(FeatureId f) {
        List<Result> out = new ArrayList<>();
        menu.run(f, out::add);
        settled();
        run(1_000);
        assertThat(out).hasSize(1);
        assertWithMessage(f.id).that(out.get(0).kind).isEqualTo(ResultKind.DONE);
        return read();
    }

    @Test public final void aResetOfOtherSettingsLeavesTheDynamicBlackOn() throws Exception {
        everyModel(m -> {
            int seen = 0;
            for (FeatureId f : RESETS) {
                evening(() -> answer(Get.DARK, 1));
                if (!menu.implemented().contains(FeatureId.PICTURE_DYNAMIC_BLACK)) return;       // the stock of this unit has none
                if (!menu.implemented().contains(f)) continue;
                boolean its = WITH_THE_BLACK.contains(f) || f == FeatureId.PICTURE_RESET && oneReset();
                assertWithMessage(m + " " + f).that(reset(f).get(FeatureId.PICTURE_DYNAMIC_BLACK)).isEqualTo(its ? "off" : "on");
                evening(() -> { });
                assertWithMessage(m + " " + f + ", it was off").that(reset(f).get(FeatureId.PICTURE_DYNAMIC_BLACK)).isEqualTo("off");
                seen++;
            }
            assertThat(seen).isAtLeast(3);
        });
    }

    /** Before, the rows went on showing the values of the user, and those came back with the next picture of the input. */
    @Test public final void theRowsSayWhatAStyleOfTheGameMenuHasPutOnTheScreen() throws Exception {
        everyModel(m -> {
            int[][][] rows = new int[4][5][];
            rows[1][RPG] = RPG_VALUES;
            StyleTable table = ReflectionHelpers.callConstructor(StyleTable.class);
            System.arraycopy(rows, 0, ReflectionHelpers.<int[][][]>getField(table, "rows"), 0, rows.length);
            ReflectionHelpers.setStaticField(StyleTable.class, "sTable", table);
            ReflectionHelpers.setStaticField(StyleTable.class, "sModel", Family.model());
            evening(() -> {
                answer(Get.SOURCE, HDMI_1);
                answer(Get.PICTURE_MODE, GAME_PICTURE);
                answer(Get.STYLE, RPG);
                game(true, false, 1);
            });
            GameMenuIo games = Family.gameIo(app);
            if (games == null) return;                                         // this unit has no game menu
            GameDoors.open(games, 1);
            settled();
            List<Integer> back = new ArrayList<>();
            GameDoors.set(games, GameDoors.STYLE, RPG, 1, back::add);
            settled();
            run(1_000);
            settled();
            assertWithMessage(m).that(back).containsExactly(RPG);
            MenuState now = read();
            FeatureId[] shown = {FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_WB2_RED_GAIN,
                    FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET};
            for (int i = 0; i < shown.length; i++) assertWithMessage(m + " " + shown[i]).that(now.get(shown[i])).isEqualTo(String.valueOf(RPG_VALUES[i]));
        });
    }

    /** The vendor may go on telling a game of an input over the apps. It can be switched off only on HDMI, so it closes nothing here. */
    @Test public final void aGameOfAnInputClosesNoRowOverTheApps() throws Exception {
        everyModel(m -> {
            evening(() -> game(true, false, 1));
            MenuState now = read();
            for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MODE, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_NOISE}) {
                assertWithMessage(m + " " + f).that(menu.locked(f, now)).isNull();
                assertWithMessage(m + " " + f).that(menu.blocked(f, null, now)).isNull();
            }
            evening(() -> {
                answer(Get.SOURCE, HDMI_1);
                game(true, false, 1);
            });
            assertWithMessage(m + ", on HDMI").that(menu.blocked(FeatureId.PICTURE_MODE, null, read())).isNotNull();
        });
    }
}
