// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.aipq.StyleTable;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.model.Unit;
import org.robolectric.util.ReflectionHelpers;

/**
 * A style of the game menu and the picture settings of every MT9681 model, over the real client: the rows say what the style has put on the screen
 * (GameStylesTest has the rules), and a reset in the game gives it back.
 */
public final class Mt9681GameStyleTest extends Mt9681Evening {
    private static final int RPG = 2;
    private static final FeatureId[] ROWS = {FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_WB2_RED_GAIN,
            FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET};
    private static final String[] STYLE = {"50", "50", "50", "30", "50", "36", "34", "50", "50", "50"};

    /** A game runs on HDMI 2 of {@code model}, whose own file has the table. */
    private GameWrites game(String model) {
        int[] values = new int[STYLE.length];
        for (int i = 0; i < values.length; i++) values[i] = Integer.parseInt(STYLE[i]);
        StyleTable table = ReflectionHelpers.callConstructor(StyleTable.class);
        ReflectionHelpers.<int[][][]>getField(table, "rows")[HDMI_2][RPG] = values;
        ReflectionHelpers.setStaticField(StyleTable.class, "sTable", table);
        ReflectionHelpers.setStaticField(StyleTable.class, "sModel", Unit.model());
        ReflectionHelpers.setStaticField(Mt9681Game.class, "sWrites", null);
        input(HDMI_2);
        game(ON, 0);
        FakeVendor.answers("getGamePictureMode", RPG);
        return Mt9681Game.writes(app);
    }

    @After public void noTable() {
        for (String f : new String[] {"sTable", "sModel"}) ReflectionHelpers.setStaticField(StyleTable.class, f, null);
        ReflectionHelpers.setStaticField(Mt9681Game.class, "sWrites", null);
    }

    private void pick(GameWrites w) {
        w.lane().post("open", 0, h -> w.read(h, HDMI_2), () -> { });
        List<Integer> back = new ArrayList<>();
        w.item(GameItem.PICTURE, RPG, HDMI_2, (h, raw) -> back.add(raw));
        pass(1_000);
        assertThat(back).containsExactly(RPG);
    }

    private void rowsSay(String what) {
        MenuState now = read();
        int seen = 0;
        for (int i = 0; i < ROWS.length; i++) {
            if (!ProjectorFeatures.offers(menu.implemented(), ROWS[i])) continue;
            assertWithMessage(what + " " + ROWS[i]).that(now.get(ROWS[i])).isEqualTo(STYLE[i]);
            seen++;
        }
        assertWithMessage(what).that(seen).isAtLeast(4);
    }

    @Test public void theRowsSayWhatAStyleHasPutOnTheScreen() {
        everyModelWith(FeatureId.GAME_MODE, m -> {
            GameWrites w = game(m);
            FakeVendor.answers("getSharpness", 80);
            FakeVendor.answers("getColorTempGreenGain", 18);
            sent();
            pick(w);
            assertWithMessage(m).that(sent()).containsAtLeast("setGamePictureMode 2,2", "setTvDynamicContrastEnable 0,0", "setSharpness 0,30").inOrder();
            rowsSay(m);
        });
    }

    /** The vendor keeps the picture mode of the user while a game runs, also one that the user has made (51..60), and the colour space is that of this mode. */
    @Test public void theColourSpaceOfAModeOfTheUserIsReadInTheGameMenuToo() {
        everyModelWith(FeatureId.GAME_MODE, m -> {
            GameWrites w = game(m);
            pictureMode(51);
            GameRead[] now = new GameRead[1];
            w.lane().post("open", 0, h -> now[0] = w.read(h, HDMI_2), () -> { });
            List<Integer> back = new ArrayList<>();
            w.item(GameItem.COLOR_SPACE, 2, HDMI_2, (h, raw) -> back.add(raw));
            pass(1_000);
            assertWithMessage(m).that(now[0].raw(GameItem.COLOR_SPACE)).isEqualTo(4);
            assertWithMessage(m).that(back).containsExactly(2);
            List<String> calls = sentOf("switchDispColorSpace", "getDispColorSpace");
            assertWithMessage(m).that(calls).containsAtLeast("getDispColorSpace 2,51", "switchDispColorSpace 2", "getDispColorSpace 2,51").inOrder();
        });
    }

    @Test public void aResetInTheGameGivesTheStyleBack() {
        everyModelWith(FeatureId.PICTURE_RESET, m -> {
            if (!menu.implemented().contains(FeatureId.GAME_MODE)) return;
            game(m);
            FakeVendor.answers("getSharpness", 80);
            assertThat(run(FeatureId.PICTURE_RESET).after).isNotNull();
            pass(1_000);
            assertWithMessage(m).that(sent()).containsAtLeast("ResetPictureToDefault 0,0,1", "ResetPictureToDefault 0,0,2", "setSharpness 0,30", "setGamePictureMode 2,2").inOrder();
            rowsSay(m);
        });
    }
}
