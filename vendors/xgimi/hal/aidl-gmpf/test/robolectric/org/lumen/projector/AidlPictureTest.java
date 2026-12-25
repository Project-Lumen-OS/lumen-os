// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.provider.Settings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.panel.AidlRows;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.GmpfTables;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * The picture mode and the colour temperature of the AIDL gmpf projectors: what the menu says for an answer of the vendor,
 * and what the vendor is sent for a choice. Two models with two stock trees: the G0130 and the G0147.
 */
@Config(shadows = FakeServices.class)
public final class AidlPictureTest extends GmpfSession {
    /** The vendor's calls as {@link FakeServices} names them. */
    private static final String SET_MODE = "GmTv 33", MODE = "GmTv 34", NEW_USER_MODE = "GmTv 195", SET_LUMENS_MODE = "Display 4",
            LUMENS_MODE = "Display 5";

    private GmpfFeatures menu;

    @Before public void process() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "");
    }

    @Override protected void boot() {
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    /** The app on a unit of {@code model}, its tables read as at the app's start. */
    private void on(String model) throws Exception {
        Path data = Path.of(System.getProperty("lumen.gsi"), "devices", model.toLowerCase(java.util.Locale.ROOT), "hal");
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows", ClassParameter.from(String.class, Files.readString(data.resolve("model_features.tsv"))));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, model), ClassParameter.from(String.class, "<features/>"));
        PictureModes.load(() -> Files.newInputStream(data.resolve("picture_modes.tsv")));
        boot();
        Vendor.ANSWERS.put(SET_MODE, 1);
        menu = AidlRows.menu(app);
    }

    private MenuState read() {
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settled();
        return out[0];
    }

    private String shown(FeatureId f, String getter, int answer) {
        Vendor.ANSWERS.put(getter, answer);
        return read().get(f);
    }

    private Result set(FeatureId f, String value) {
        Result[] out = new Result[1];
        Vendor.calls();
        menu.set(f, value, r -> out[0] = r);
        settled();
        return out[0];
    }

    private void settled() {
        settle();
        ShadowLooper.idleMainLooper();
        settle();
    }

    private static boolean sent(String call) { return order().contains(call); }

    @Test public void eachModelNamesTheModesOfItsOwnTree() throws Exception {
        on("G0130");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("standard");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 16)).isEqualTo("ai");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 28)).isEqualTo("other");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isEqualTo("standard");
        on("G0147");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("movie");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 28)).isEqualTo("bright");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 17)).isEqualTo("balanced");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isNull();
    }

    @Test public void dynamicsAndBalanceReachTheVendorAsThemselves() throws Exception {
        on("G0147");
        Vendor.ANSWERS.put(MODE, 9);
        assertThat(set(FeatureId.PICTURE_MODE, "bright").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_MODE + "(0, 28)")).isTrue();
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "balanced").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_LUMENS_MODE + "(17)")).isTrue();
    }

    @Test public void aModeOfAnotherTreeIsNeverSent() throws Exception {
        on("G0147");
        Vendor.ANSWERS.put(MODE, 9);
        for (String token : new String[] {"standard", "color_accuracy", "office", "game", "other"}) {
            assertThat(set(FeatureId.PICTURE_MODE, token).kind).isEqualTo(ResultKind.FAILED);
            assertThat(order().stream().noneMatch(c -> c.startsWith(SET_MODE + "("))).isTrue();
        }
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "standard").kind).isEqualTo(ResultKind.FAILED);
        assertThat(order().stream().noneMatch(c -> c.startsWith(SET_LUMENS_MODE + "("))).isTrue();
    }

    @Test public void theModeInUseIsNotSentAgain() throws Exception {
        on("G0147");
        Vendor.ANSWERS.put(MODE, 28);
        assertThat(set(FeatureId.PICTURE_MODE, "bright").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_MODE + "(0, 28)")).isFalse();
        // a mode of the user in use, and a stock mode picked: it goes out
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"Kino\",\"value\":51}]");
        Vendor.ANSWERS.put(MODE, 51);
        set(FeatureId.PICTURE_MODE, "bright");
        assertThat(sent(SET_MODE + "(0, 28)")).isTrue();
    }

    @Test public void theGamePictureIsNamedAndLocked() throws Exception {
        on("G0130");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 4)).isEqualTo("game");
        Result r = set(FeatureId.PICTURE_MODE, "sport");
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo("blocked_game");
        assertThat(sent(SET_MODE + "(0, 9)")).isFalse();
    }

    @Test public void aModeOfTheUserIsOneThatTheStockListNames() throws Exception {
        on("G0130");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 51)).isEqualTo("other");
        assertThat(set(FeatureId.PICTURE_MODE, "custom_51").kind).isEqualTo(ResultKind.FAILED);
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"Kino\",\"value\":51}]");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 51)).isEqualTo("custom_51");
    }

    @Test public void aNewModeIsTheUsersBeforeItHasItsName() throws Exception {
        on("G0130");
        Vendor.ANSWERS.put(NEW_USER_MODE, 52);
        Vendor.ANSWERS.put(MODE, 52);
        Result[] out = new Result[1];
        menu.run(FeatureId.PICTURE_CUSTOM_NEW, r -> out[0] = r);
        settled();
        assertThat(out[0].kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_MODE + "(0, 52)")).isTrue();
        assertThat(out[0].after.get(FeatureId.PICTURE_MODE)).isEqualTo("custom_52");
    }

    @Test public void theSignalCardSaysWhatTheMenuSays() throws Exception {
        on("G0147");
        assertThat(Family.pictureNow(app, 28).token).isEqualTo("bright");
        assertThat(Family.pictureNow(app, 4).token).isEqualTo("game");
        assertThat(GmpfTables.memcToken(2)).isEqualTo("medium");
        assertThat(GmpfTables.memcToken(9)).isNull();
    }
}
