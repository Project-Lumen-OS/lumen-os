// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.MenuTokens;

/** The page of the dynamic black, which the stock has from 1.3.38 on in place of the switch: one state, a level, and two masks for subtitles. */
public final class DarkScenePageTest extends Mt9681Evening {
    private static final FeatureId SWITCH = FeatureId.PICTURE_DB_SWITCH, LEVEL = FeatureId.PICTURE_DB_LEVEL, RESET = FeatureId.PICTURE_DB_RESET, OLD = FeatureId.PICTURE_DYNAMIC_BLACK,
            TOP = FeatureId.PICTURE_DB_SUBTITLE_TOP, BOTTOM = FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, TUNING = FeatureId.PICTURE_BLACK_TUNING;

    /** A firmware that has the calls has the page and not the old switch, an older one the other way round. */
    @Test public void aFirmwareHasThePageOrTheSwitch() {
        for (String m : MODELS) {
            for (Stock s : Stock.values()) {
                if (!org.lumen.hal.GmpfModel.ruleOf(code(m)).accepted(s.hash(), s.version)) continue;
                on(m, s);
                read();
                boolean page = s.has("getDynamicBlackLevel") && (s == Stock.X50_V1338 || s == Stock.TITAN_V1344), black = Model.of(m).menu.has(OLD);
                String what = m + " " + s;
                for (FeatureId row : new FeatureId[] {SWITCH, LEVEL, TOP, BOTTOM}) assertWithMessage(what + row).that(menu.implemented().contains(row)).isEqualTo(page && black);
                assertWithMessage(what).that(menu.implemented().contains(OLD)).isEqualTo(black && !page);
                assertWithMessage(what).that(sentOf("getDynamicBlackLevel").isEmpty()).isEqualTo(!page || !black);
                if (page) refused(what, choose(OLD, "on"), "unavailable");
                else refused(what, choose(LEVEL, "high"), "unavailable");
            }
        }
    }

    @Test public void theSwitchAndTheLevel() {
        for (String m : new String[] {"g0111", "g0100", "h0063"}) {
            on(m);
            assertThat(shows(SWITCH)).isEqualTo("off");
            done(m, choose(SWITCH, "on"), "setDynamicBlackType 1");
            done(m, choose(LEVEL, "high"), "setDynamicBlackLevel 3");
            assertThat(shows(LEVEL)).isEqualTo("high");
            done(m, choose(LEVEL, "low"), "setDynamicBlackLevel 1");
            failed(m, choose(LEVEL, "medium"));
            FakeVendor.answers("getDynamicBlackLevel", 2);
            assertWithMessage(m + ", as the stock shows every other one").that(shows(LEVEL)).isEqualTo("low");
            FakeVendor.stubborn("setDynamicBlackLevel", true);
            failed(m, choose(LEVEL, "high"), "setDynamicBlackLevel 3");
            pictureMode(AI);
            if (ModelMenu.of(code(m)).offered(AI)) refused(m, choose(LEVEL, "high"), PictureSettingsRule.NOTE_AI);
            pictureMode(OFFICE);
            refused(m, choose(SWITCH, "off"), "black_not_office");
        }
    }

    /** One state for the page, its masks and the slider of the tuning beside it. */
    @Test public void whatHangsOnTheSwitchGoesWithIt() {
        on("g0111");
        MenuState now = read();
        for (FeatureId row : new FeatureId[] {TOP, BOTTOM}) assertThat(now.disabled(row)).isTrue();
        assertThat(now.disabled(LEVEL)).isFalse();
        assertThat(now.hidden(TUNING)).isTrue();
        refused("", choose(TUNING, "3"), "unavailable");
        Result r = choose(SWITCH, "on");
        for (FeatureId row : new FeatureId[] {TOP, BOTTOM}) assertThat(r.after.disabled(row)).isFalse();
        assertThat(r.after.hidden(TUNING)).isFalse();
        assertThat(r.after.number(TUNING)).isEqualTo(0);
    }

    /** No unit has shown the reset of the masks yet, so no table names its row. The app is ready for the one that will. */
    @Test public void theResetOfTheMasksWaitsForItsRow() throws IOException {
        on("g0111");
        assertThat(menu.implemented()).doesNotContain(RESET);
        assertThat(run(RESET).kind).isEqualTo(ResultKind.REFUSED);
        ModelMenu.load(name -> {
            String table = Files.readString(Model.of("g0111").asset(name));
            return new ByteArrayInputStream(table.replace("picture.db_page.subtitle_bottom", "picture.db_page.subtitle_bottom picture.db_page.reset").getBytes(StandardCharsets.UTF_8));
        });
        opens();
        refused("off", run(RESET), MenuTokens.R_DB_OFF);
        FakeVendor.answers("getDynamicBlackType", 1);
        FakeVendor.answers("resetDynamicBlackSubtitleRegion", 0);
        done("", run(RESET), "resetDynamicBlackSubtitleRegion");
        FakeVendor.answers("resetDynamicBlackSubtitleRegion", -1);
        failed("", run(RESET), "resetDynamicBlackSubtitleRegion");
    }
}
