// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Mt9681Unit;
import org.lumen.projector.hal.FakeVendor;
import org.robolectric.util.ReflectionHelpers;

/** The game mode that an MT9681 projector gives a console by itself: only where the user asked for it (GameHoldTest has the rules). */
public final class Mt9681ConsolesTest extends Mt9681Evening {
    private GameHold hold;
    private Looper game;
    private ConsoleRows rows;

    /** HDMI 2 of {@code model} comes to the window, and nobody has chosen anything. */
    private void starts(String model) {
        on(model);
        forget();
        Mt9681Unit.nothingWaits();
        Settings.Secure.putInt(app.getContentResolver(), "tv_user_setup_complete", 1);
        app.getSharedPreferences("lumen_game", Context.MODE_PRIVATE).edit().clear().commit();
        ReflectionHelpers.setField(InputWindow.get(), "session", HDMI_2);
        Mt9681Game.install(app);
        hold = ReflectionHelpers.getStaticField(Mt9681Game.class, "sHold");
        game = ReflectionHelpers.<Handler>getField(ReflectionHelpers.getField(hold, "timer"), "h").getLooper();
        rows = new ConsoleRows(new GamePrefs(app, false), hold::settings);
        input(HDMI_2);
        FakeVendor.answersStruct("getVideoInfo", 3840, 2160, 6000, 1, 0);
        hold.shown(HDMI_2);
        time(4_000);
        FakeVendor.asked();
    }

    @After public void forget() {
        if (game != null) game.quit();
        game = null;
        ReflectionHelpers.setField(InputWindow.get(), "session", InputWindow.NONE);
        for (String f : new String[] {"sHold", "sSession", "sKeep", "sWrites"}) ReflectionHelpers.setStaticField(Mt9681Game.class, f, null);
    }

    private void time(long ms) {
        for (long t = 0; t < ms; t += 250) {
            shadowOf(game).idle();
            pass(250);
            shadowOf(game).idle();
        }
        settle();
    }

    private void choose(FeatureId row, boolean on) {
        List<ResultKind> done = new ArrayList<>();
        rows.set(row, on ? "on" : "off", r -> done.add(r.kind));
        assertThat(done).containsExactly(ResultKind.DONE);
    }

    private void lasts(String what, boolean runs) {
        for (int i = 0; i < 30 && gameRuns() != runs; i++) time(1_000);
        assertWithMessage(what).that(gameRuns()).isEqualTo(runs);
    }

    @Test public void aMarkedInputHasTheGameModeAndGivesItBack() {
        everyModelWith(FeatureId.GAME_MODE, m -> {
            starts(m);
            assertWithMessage(m + ", untouched").that(gameRuns()).isFalse();
            choose(FeatureId.GAME_INPUT_CONSOLE, true);
            lasts(m + ", marked", true);
            choose(FeatureId.GAME_INPUT_CONSOLE, false);
            lasts(m + ", no longer", false);
        });
    }

    @Test public void theSpeedForConsolesGoesOutBeforeTheGameMode() {
        starts("g0111");
        FakeVendor.effect.accept("setGameModeOption " + GameState.BASIC);
        FakeVendor.answers("getGameModeOption", GameState.BASIC);
        choose(FeatureId.GAME_HFR_CONSOLES, true);
        choose(FeatureId.GAME_INPUT_CONSOLE, true);
        lasts("marked", true);
        assertThat(sentOf("setGameModeOption", "setGameModeState")).containsAtLeast("setGameModeOption " + GameState.BASIC_HFR, "setGameModeState " + ON).inOrder();
    }

    /** The vendor has no game mode in 3D, and no console is judged without a picture. */
    @Test public void withoutAPictureOrIn3dNothingStarts() {
        starts("g0111");
        FakeVendor.answers("getCurrent3DFormat", 2);
        choose(FeatureId.GAME_INPUT_CONSOLE, true);
        time(10_000);
        assertThat(sentOf("setGameModeState")).isEmpty();
        starts("g0111");
        FakeVendor.answers("getVideoInfo", 0, 0);
        FakeVendor.answers("getSignalStatus", 1);
        choose(FeatureId.GAME_INPUT_CONSOLE, true);
        time(10_000);
        assertThat(sentOf("setGameModeState")).isEmpty();
    }
}
