// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.provider.Settings;

import java.util.List;
import java.util.function.Consumer;

import org.junit.Test;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.menu.ContentKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.video.ImaxAnswer;

/** The picture modes that are not a number of the common list: those of Dolby Vision, IMAX Enhanced with its thread, and the user's own. */
public final class DolbyAndImaxTest extends Mt9681Evening {
    private static final FeatureId MODE = FeatureId.PICTURE_MODE;
    private static final int IMAX = 2, OWN = 61, OWN_ID_OF_DOLBY = 101;
    private static final String IMAX_FLAG = "getExtDecInfo 13";

    // ------------------------------------------------------------------ Dolby Vision
    @Test public void dolbyVisionHasTwoModesOfItsOwn() {
        int seen = 0;
        for (String m : MODELS) {
            on(m);
            ModelMenu table = ModelMenu.of(code(m));
            if (!table.dolbyModes) continue;
            String normal = table.pictureTokens().get(1);
            refused(m, choose(MODE, "dv_bright"), "unavailable");
            content(DOLBY);
            pictureMode(OWN_ID_OF_DOLBY);
            MenuState now = read();
            assertWithMessage(m).that(now.get(MODE)).isEqualTo("dv_bright");
            assertWithMessage(m).that(now.signal()).isEqualTo(ContentKind.DOLBY);
            assertWithMessage(m).that(now.format()).isEqualTo(HdrFormat.DOLBY_VISION);
            Result r = choose(MODE, "dv_dark");
            assertWithMessage(m).that(r.after.get(MODE)).isEqualTo("dv_dark");
            assertWithMessage(m).that(r.kind).isEqualTo(ResultKind.DONE);
            assertWithMessage(m).that(sent().get(0)).isEqualTo("setDolbyVisionPicMode 1");
            assertWithMessage(m).that(choose(MODE, "dv_bright").kind).isEqualTo(ResultKind.DONE);
            assertWithMessage(m).that(sent().get(0)).isEqualTo("setDolbyVisionPicMode 0");
            FakeVendor.stubborn("setDolbyVisionPicMode", true);
            assertWithMessage(m).that(choose(MODE, "dv_dark").kind).isEqualTo(ResultKind.FAILED);
            sent();
            refused(m, choose(MODE, normal), "unavailable");
            failed(m, choose(MODE, "dv_vivid"));
            FakeVendor.answers("getDolbyVisionPicMode", 2);
            assertWithMessage(m).that(shows(MODE)).isEqualTo(PictureNow.OTHER);
            for (int other : new int[] {HDR10, HLG, 5, SDR}) {
                content(other);
                pictureMode(table.pictureId(table.pictureTokens().get(1)));
                FakeVendor.asked();
                assertWithMessage(m + other).that(shows(MODE)).isEqualTo(normal);
                assertWithMessage(m + other).that(sentOf("getDolbyVisionPicMode")).isEmpty();
            }
            seen++;
        }
        assertThat(seen).isAtLeast(7);
    }

    // ------------------------------------------------------------------ IMAX Enhanced
    /** The flag of the film counts before the kind of HDR, but Dolby Vision before both. */
    @Test public void anImaxFilmIsNamedOnlyWhereTheModeIs() {
        for (String m : MODELS) {
            on(m);
            boolean mode = ModelMenu.of(code(m)).pictureId("imax") == IMAX;
            FakeVendor.answers(IMAX_FLAG, 1);
            for (int hdr : new int[] {HDR10, SDR}) {
                content(hdr);
                MenuState now = read();
                assertWithMessage(m + hdr).that(now.signal() == ContentKind.IMAX).isEqualTo(mode);
                if (hdr == HDR10) assertWithMessage(m).that(now.format()).isEqualTo(HdrFormat.HDR10);
            }
            content(DOLBY);
            assertWithMessage(m).that(read().signal()).isEqualTo(ContentKind.DOLBY);
            FakeVendor.answers(IMAX_FLAG, 0);
            content(HDR10);
            assertWithMessage(m).that(read().signal()).isEqualTo(ContentKind.HDR10);
        }
    }

    /** The vendor has a thread for it that asks back, so the mode stands later than any other: 0.7 s to its question, 0.7 s to the picture. */
    @Test public void theVendorsImaxThreadGetsItsTimeInBothDirections() {
        for (String m : List.of("g0111", "g0155", "g0170", "g0125", "h0062", "g0104")) {
            on(m);
            slow(IMAX, 12);
            assertWithMessage(m).that(choose(MODE, "imax").kind).isEqualTo(ResultKind.DONE);
            assertWithMessage(m).that(sent().get(0)).isEqualTo("setPictureMode 0,2");
            on(m);
            pictureMode(IMAX);
            slow(SPORT, 12);
            assertWithMessage(m).that(choose(MODE, "sport").kind).isEqualTo(ResultKind.DONE);
            on(m);
            FakeVendor.stubborn("setPictureMode", true);
            assertWithMessage(m + ", a film without HDR10").that(choose(MODE, "imax").kind).isEqualTo(ResultKind.FAILED);
            assertWithMessage(m).that(sentOf("setPictureMode")).hasSize(1);
        }
    }

    /** The mode stands after so many reads. */
    private static void slow(int mode, int reads) {
        FakeVendor.stubborn("setPictureMode", true);
        Consumer<String> keeps = FakeVendor.effect;
        int[] left = {-1};
        FakeVendor.effect = call -> {
            keeps.accept(call);
            if (call.startsWith("getPictureMode") && left[0] >= 0 && left[0]-- == 0) pictureMode(mode);
        };
        left[0] = reads;
    }

    /** Without this answer the vendor drops the mode and shows that nothing was done. Its other question is one for a window that Lumen does not have. */
    @Test public void theQuestionOfTheImaxThreadIsAnswered() {
        on("g0111");
        for (String logo : new String[] {"IMAX_LOGO_OFF", "IMAX_LOGO_ON"}) {
            ImaxAnswer.onTvEvent(18, logo);
            settle();
            assertThat(sent()).containsExactly("switchDisplayImax 1");
        }
        ImaxAnswer.onTvEvent(18, "IMAX_SWITCH_WINDOW");
        ImaxAnswer.onTvEvent(18, null);
        ImaxAnswer.onTvEvent(13, "IMAX_LOGO_OFF");
        ImaxAnswer.onTvEvent(5, "picturemode:2");
        settle();
        assertThat(sent()).isEmpty();
    }

    // ------------------------------------------------------------------ the user's own modes
    private void owns(int id) {
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, id < 0 ? null : "[{\"pictureName\":\"Kino\",\"value\":" + id + "}]");
    }

    @Test public void aModeIsNamedAsTheUserKnowsIt() {
        on("g0111");
        owns(-1);
        Object[][] names = {{10, "ai"}, {16, "ai"}, {29, "color_accuracy"}, {26, "hdr_vivid"}, {31, PictureNow.OTHER}, {OWN, PictureNow.OTHER}};
        for (Object[] n : names) {
            pictureMode((int) n[0]);
            MenuState now = read();
            assertWithMessage("" + n[0]).that(now.get(MODE)).isEqualTo(n[1]);
            assertWithMessage("" + n[0]).that(now.has(FeatureId.PICTURE_CUSTOM_BASE)).isFalse();
        }
        failed("nobody has made it", choose(MODE, CustomModes.token(OWN)));
        owns(OWN);
        pictureMode(OWN);
        assertThat(shows(MODE)).isEqualTo(CustomModes.token(OWN));
    }

    @Test public void aNewModeHasItsNameBeforeAnyListHasIt() {
        on("g0111");
        owns(-1);
        pictureMode(29);
        FakeVendor.answers("CreateNewCustomImageMode", OWN);
        FakeVendor.answers("GetCustomImageModeMapping", 29);
        Result made = run(FeatureId.PICTURE_CUSTOM_NEW);
        assertThat(made.kind).isEqualTo(ResultKind.DONE);
        assertThat(made.after.get(MODE)).isEqualTo(CustomModes.token(OWN));
        assertThat(made.after.get(FeatureId.PICTURE_CUSTOM_BASE)).isEqualTo("color_accuracy");
        assertThat(sent().subList(0, 2)).containsExactly("CreateNewCustomImageMode -1", "setPictureMode 0," + OWN).inOrder();
        content(DOLBY);
        assertThat(read().hidden(FeatureId.PICTURE_CUSTOM_NEW)).isTrue();
        assertThat(run(FeatureId.PICTURE_CUSTOM_NEW).kind).isEqualTo(ResultKind.REFUSED);
        assertThat(sent()).isEmpty();
    }

    /** The card over a film reads by itself, and must say the same as the menu. */
    @Test public void theCardSaysTheSameAsTheMenu() throws Exception {
        on("g0111");
        owns(OWN);
        pictureMode(OWN);
        input(HDMI_2);
        game(ON, 0);
        assertThat(card().token).isEqualTo(PictureNow.GAME);
        assertThat(card().raw).isEqualTo(OWN);
        input(APPS);
        assertThat(card().token).isEqualTo(CustomModes.token(OWN));
        assertThat(shows(MODE)).isEqualTo(CustomModes.token(OWN));
        content(DOLBY);
        FakeVendor.answers("getDolbyVisionPicMode", 1);
        assertThat(card().token).isEqualTo("dv_dark");
        assertThat(shows(MODE)).isEqualTo("dv_dark");
    }

    private PictureNow card() {
        PictureNow[] now = new PictureNow[1];
        HalThread.post("card", g -> now[0] = Mt9681PictureNow.read(g.picture, g.hdmi, g.color, ModelMenu.of("G0111"), org.lumen.projector.panel.CustomPictures.ids(app)));
        settle();
        return now[0];
    }
}
