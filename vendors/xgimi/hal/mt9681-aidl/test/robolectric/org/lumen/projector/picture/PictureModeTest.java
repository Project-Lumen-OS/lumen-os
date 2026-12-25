// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.function.Consumer;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.Sequences;
import org.lumen.projector.model.ModelMenu;

/** The picture mode of an MT9681 projector: what a pick sends, what its slow or unwilling vendor makes of it, and when the list is closed. */
public final class PictureModeTest extends Mt9681Evening {
    private static final FeatureId MODE = FeatureId.PICTURE_MODE;
    /** The sharpness of a new picture reaches the panel only with a write that changes it. */
    private static final String[] SHARPNESS = {"setSharpness 0,51", "setSharpness 0,50"};

    private static String[] with(String first, String... more) {
        String[] out = new String[more.length + 1];
        out[0] = first;
        System.arraycopy(more, 0, out, 1, more.length);
        return out;
    }

    @Test public void aPickIsSentOnceAndTheSharpnessOfTheNewPictureAfterIt() {
        everyModelWith(MODE, m -> {
            ModelMenu table = ModelMenu.of(code(m));
            for (String token : table.pictureTokens()) {
                int id = table.pictureId(token);
                pictureMode(id == SPORT ? AI : SPORT);
                Result r = token.equals("performance") ? yes(MODE, token) : choose(MODE, token);
                String set = "setPictureMode 0," + id;
                boolean page = id != AI && id != PERFORMANCE;                       // the picture settings of these two are closed
                done(m + " " + token, r, page ? with(set, SHARPNESS) : with(set));
                assertWithMessage(m).that(r.after.get(MODE)).isEqualTo(token);
            }
        });
    }

    @Test public void theModeThatRunsIsNotSentAgain() {
        on("g0111");
        done("", choose(MODE, "sport"), SHARPNESS);
    }

    @Test public void aModeOfAnotherTreeIsNotSent() {
        on("g0155");
        failed("soft", choose(MODE, "soft"));
        on("g0111");
        failed("movie", choose(MODE, "movie"));
        failed("performance", yes(MODE, "performance"));
        pictureMode(1);
        assertWithMessage("Standard on another tree").that(shows(MODE)).isEqualTo(PictureNow.OTHER);
    }

    /** The vendor needs a moment, or does not take the mode at all: it is asked for about a second, and told once. */
    @Test public void aVendorThatIsLateIsAskedAgainAndNotToldAgain() {
        on("g0111");
        int[] late = {2};
        Consumer<String> keeps = FakeVendor.effect;
        FakeVendor.stubborn("setPictureMode", true);
        FakeVendor.effect = call -> {
            keeps.accept(call);
            if (call.startsWith("getPictureMode") && late[0]-- == 0) pictureMode(29);
        };
        Result r = choose(MODE, "color_accuracy");
        assertThat(r.after.get(MODE)).isEqualTo("color_accuracy");
        done("", r, with("setPictureMode 0,29", SHARPNESS));
    }

    @Test public void aVendorThatKeepsItsModeIsBelieved() {
        on("g0111");
        FakeVendor.stubborn("setPictureMode", true);
        Result r = choose(MODE, "office");
        assertThat(r.after.get(MODE)).isEqualTo("sport");
        List<String> calls = sentOf("setPictureMode", "getPictureMode", "setSharpness");
        assertThat(calls.stream().filter(c -> c.startsWith("setPictureMode"))).hasSize(1);
        assertThat(calls.size()).isAtLeast(5);
        assertThat(calls).doesNotContain(SHARPNESS[0]);
        assertThat(r.kind).isEqualTo(ResultKind.FAILED);
        assertThat(Sequences.PICTURE_READ_TRIES * Sequences.PICTURE_READ_GAP_MS).isAtMost(1200L);
    }

    /** The stock warns of the heat and stands on its Switch button. */
    @Test public void thePerformanceModeAsksFirstUnlessItRuns() {
        for (String m : MODELS) {
            on(m);
            if (ModelMenu.of(code(m)).pictureId("performance") < 0) continue;
            Result r = choose(MODE, "performance");
            assertWithMessage(m).that(r.kind).isEqualTo(ResultKind.ASK);
            assertWithMessage(m).that(r.confirm.message).isEqualTo("pm_performance_desc");
            assertWithMessage(m).that(r.confirm.okFirst).isTrue();
            assertWithMessage(m).that(r.after.get(MODE)).isEqualTo("sport");
            assertWithMessage(m).that(sent()).isEmpty();
            done(m, yes(MODE, "performance"), "setPictureMode 0,5");
            done(m, choose(MODE, "performance"));
        }
    }

    // ------------------------------------------------------------------ the game mode
    /** The vendor runs its own picture then, and the row says so. */
    @Test public void whileTheGameModeRunsTheListIsClosed() {
        everyModelWith(FeatureId.GAME_MODE, m -> {
            content(HDR10);
            input(HDMI_2);
            game(ON, 0);
            MenuState now = read();
            assertWithMessage(m).that(now.get(MODE)).isEqualTo(PictureNow.GAME);
            assertWithMessage(m).that(menu.locked(MODE, now).res).isEqualTo(PictureSettingsRule.NOTE_GAME);
            String other = ModelMenu.of(code(m)).pictureTokens().get(0);
            assertWithMessage(m).that(menu.blocked(MODE, other, now).res).isEqualTo(PictureSettingsRule.NOTE_GAME);
            refused(m, choose(MODE, other), PictureSettingsRule.NOTE_GAME);
            game(OFF, 0);
            now = read();
            assertWithMessage(m).that(menu.locked(MODE, now)).isNull();
            assertWithMessage(m).that(choose(MODE, other).kind).isEqualTo(ResultKind.DONE);
            assertWithMessage(m).that(sent()).contains("setPictureMode 0," + ModelMenu.of(code(m)).pictureId(other));
        });
    }

    /** The game mode is one of HDMI: at home the user's own mode stands there and can be chosen, also if the vendor has not left the game mode. */
    @Test public void atHomeAfterAGameTheRowIsTheUsersAgain() {
        for (int vendor : new int[] {OFF, ON}) {
            on("h0062");
            input(HDMI_2);
            game(ON, 0);
            assertThat(shows(MODE)).isEqualTo(PictureNow.GAME);
            input(APPS);
            game(vendor, 0);
            MenuState now = read();
            assertThat(now.get(MODE)).isEqualTo("sport");
            assertThat(menu.locked(MODE, now)).isNull();
            Result r = choose(MODE, "movie");
            assertThat(r.after.get(MODE)).isEqualTo("movie");
            done("", r, with("setPictureMode 0,29", SHARPNESS));
        }
    }
}
