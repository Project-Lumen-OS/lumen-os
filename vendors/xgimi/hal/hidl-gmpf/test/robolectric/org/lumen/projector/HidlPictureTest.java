// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.HidlRows;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/**
 * The picture mode and the colour temperature of the HIDL gmpf projectors: what the menu says for an answer of the vendor,
 * and what the vendor is sent for a choice. The Z9X and an RS 20, whose tree has no Standard and a third colour temperature.
 */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlPictureTest extends GmpfSession {
    private static final String Z9X = "devices/g0082/hal", RS20 = "vendors/xgimi/lines/rs20/hal";
    private static final String MODE = "666", LUMENS_MODE = "175";

    private GmpfFeatures menu;

    @Before public void process() { ShadowProcess.setPid(4321); }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    private void on(String data) {
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.gsi"), data, "picture_modes.tsv")));
        boot();
        Vendor.ANSWERS.put("667", 1);
        menu = HidlRows.menu(app);
    }

    private String shown(FeatureId f, String getter, int answer) {
        Vendor.ANSWERS.put(getter, answer);
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settle();
        return out[0].get(f);
    }

    /** The kind of the answer, null for a value that the adapter does not know. */
    private ResultKind set(FeatureId f, String value) {
        Result[] out = new Result[1];
        Vendor.calls();
        menu.set(f, value, r -> out[0] = r);
        settle();
        return out[0].kind;
    }

    @Test public void eachModelNamesTheModesOfItsOwnTree() {
        on(Z9X);
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("standard");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 4)).isEqualTo("game");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 7)).isEqualTo("other");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isEqualTo("");
        on(RS20);
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("other");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isEqualTo("color_temp_2");
    }

    @Test public void aChoiceIsSentWithTheValueOfTheModel() {
        on(Z9X);
        assertThat(set(FeatureId.PICTURE_MODE, "color_accuracy")).isEqualTo(ResultKind.DONE);
        assertThat(order()).contains("667(0, 29)");
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "color_temp_1")).isEqualTo(ResultKind.DONE);
        assertThat(order()).contains("174(17)");
        on(RS20);
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "color_temp_2")).isEqualTo(ResultKind.DONE);
        assertThat(order()).contains("174(0)");
    }

    @Test public void whatTheModelDoesNotHaveIsNeverSent() {
        on(RS20);
        for (String token : new String[] {"standard", "game", "other"}) {
            assertThat(set(FeatureId.PICTURE_MODE, token)).isEqualTo(ResultKind.FAILED);
            assertThat(order().stream().noneMatch(c -> c.startsWith("667("))).isTrue();
        }
    }
}
