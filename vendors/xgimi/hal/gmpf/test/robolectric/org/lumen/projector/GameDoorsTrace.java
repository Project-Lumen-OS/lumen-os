// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.game.GameHold;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.panel.AppStore;
import org.lumen.projector.panel.GameDoors;
import org.lumen.projector.panel.GameMenuIo;
import org.lumen.projector.ui.Notify;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;

/**
 * The game mode of a gmpf projector on its real clients. A speed chosen in the projector menu and in the game menu: the vendor is
 * sent the same, the automatic game mode hears that the keystone is the full frame, and the user is told once. An input with a
 * console: the vendor is sent the game mode, and its end (GameHoldTest has the evenings).
 */
public abstract class GameDoorsTrace extends GmpfSession {
    /** Speeds of the vendor. */
    protected static final int BASIC_HFR = 1, TOP_HFR = 2;
    private static final int GAME_RUNS = 0, GAME_WAITS = 1, MANUAL = 0, AUTO = 1;
    private ProjectorFeatures menu;
    private GameMenuIo gameMenu;

    /** The calls that set something, of {@code all}. */
    protected abstract List<String> sent(List<String> all);

    /** What the family's stock sends for top speed on HDMI 1, and for the way back with VRR on. */
    protected abstract String[] toTopSpeed();

    protected abstract String[] toBasic();

    /** The process of the app, HDMI 1 on the window, a game with the speed {@code option}. */
    protected abstract void game(int option);

    protected final int[] running(int option) { return new int[] {GAME_RUNS, MANUAL, option}; }

    /** The vendor answers {@code prop} for the game mode of HDMI 1, whose picture is stable. */
    protected abstract void prop(int[] prop);

    /** The one call that switches the game mode on, or off. */
    protected abstract String game(boolean on);

    @Before public final void doors() {
        ReflectionHelpers.setStaticField(GmpfGame.class, "sWrites", null);
        ReflectionHelpers.setStaticField(GmpfBase.class, "sWrittenOpt", null);
        boot();
        TestWindow.open();
        menu = Family.menu().features(app);
        gameMenu = Family.gameIo(app);
    }

    @After public final void leave() {
        ReflectionHelpers.setStaticField(GmpfGame.class, "sWrites", null);
        ReflectionHelpers.setStaticField(GmpfBase.class, "sWrittenOpt", null);
        Notify.setHeld(false);
        TestWindow.close();
        ReflectionHelpers.setStaticField(GmpfGame.class, "sHold", null);
        GamePicture.installOwn(null);
        ReflectionHelpers.<List<?>>getField(InputWindow.get(), "listeners").clear();
        ReflectionHelpers.<List<?>>getStaticField(TvEvents.class, "SINKS").clear();
        ReflectionHelpers.<List<?>>getStaticField(AppStore.class, "MODULES").clear();
    }

    private void start(int option) {
        ReflectionHelpers.setStaticField(GmpfBase.class, "sWrittenOpt", null);
        app.getSharedPreferences("lumen_game", Context.MODE_PRIVATE).edit().clear().commit();
        game(option);
        menu.read(s -> { });
        run(100);
        order();
    }

    private boolean fullFrame() { return app.getSharedPreferences("lumen_game", Context.MODE_PRIVATE).getBoolean("kst_neutral", false); }

    private List<String> row(String speed) {
        List<Result> out = new ArrayList<>();
        menu.setConfirmed(FeatureId.GAME_SPEED, speed, out::add);
        run(2_000);
        assertThat(out).hasSize(1);
        assertThat(out.get(0).kind).isEqualTo(ResultKind.DONE);
        return sent(order());
    }

    private List<String> inTheGameMenu(int option) {
        List<Integer> out = new ArrayList<>();
        GameDoors.open(gameMenu, 1);
        run(100);
        order();
        GameDoors.set(gameMenu, GameDoors.SPEED, option, 1, out::add);
        run(2_000);
        assertThat(out).containsExactly(option);
        return sent(order());
    }

    @Test public final void topSpeedIsTheSameFromBothMenus() {
        start(BASIC_HFR);
        assertThat(row("top_speed_hfr")).containsExactlyElementsIn(toTopSpeed()).inOrder();
        assertWithMessage("the automatic game mode knows of the full frame").that(fullFrame()).isTrue();
        start(BASIC_HFR);
        assertThat(inTheGameMenu(TOP_HFR)).containsExactlyElementsIn(toTopSpeed()).inOrder();
        assertThat(fullFrame()).isTrue();
    }

    @Test public final void theWayBackIsTheSameFromBothMenus() {
        start(TOP_HFR);
        assertThat(row("basic_hfr")).containsExactlyElementsIn(toBasic()).inOrder();
        start(TOP_HFR);
        assertThat(inTheGameMenu(BASIC_HFR)).containsExactlyElementsIn(toBasic()).inOrder();
        assertThat(fullFrame()).isFalse();
    }

    /** The game menu shows a note of its own. */
    @Test public final void theNoteOfTopSpeedComesFromTheMenuThatWasUsed() {
        Notify.setHeld(true);
        ReflectionHelpers.setStaticField(Notify.class, "sHeldTitle", null);
        start(BASIC_HFR);
        inTheGameMenu(TOP_HFR);
        assertThat((CharSequence) ReflectionHelpers.getStaticField(Notify.class, "sHeldTitle")).isNull();
        start(BASIC_HFR);
        row("top_speed_hfr");
        assertThat(String.valueOf((CharSequence) ReflectionHelpers.getStaticField(Notify.class, "sHeldTitle"))).isEqualTo("panel_speed_top_note");
        ReflectionHelpers.setStaticField(Notify.class, "sHeldTitle", null);
    }

    /** The setters in {@code ms}, with the thread of the automatic game mode. */
    private List<String> evening(GameHold hold, long ms) {
        SafeHandler own = ReflectionHelpers.getField(ReflectionHelpers.getField(hold, "timer"), "h");
        for (long t = 0; t < ms; t += 100) {
            run(100);
            shadowOf(own.getLooper()).idle();
            settle();
        }
        return sent(order());
    }

    /** What the game mode said in this test. */
    private static String log() {
        StringBuilder out = new StringBuilder();
        for (ShadowLog.LogItem i : ShadowLog.getLogsForTag("LumenGame")) out.append(i.msg).append('\n');
        return out.toString();
    }

    @Test public final void anInputWithAConsoleGetsTheGameModeAndGivesItBack() {
        start(BASIC_HFR);
        prop(new int[] {GAME_WAITS, AUTO, BASIC_HFR});
        for (String over : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), over, 1);
        SharedPreferences file = app.getSharedPreferences("lumen_game", Context.MODE_PRIVATE);
        file.edit().putBoolean("console_port_1", true).commit();
        GmpfGame.install(app);
        GameHold hold = ReflectionHelpers.getStaticField(GmpfGame.class, "sHold");
        hold.shown(1);
        List<String> sent = evening(hold, 5_000);
        assertWithMessage(log()).that(sent).containsExactly(game(true));
        assertWithMessage("what the user had").that(file.getInt("prev_state_1", -1)).isEqualTo(2);
        prop(new int[] {GAME_RUNS, AUTO, BASIC_HFR});
        assertThat(evening(hold, 10_000)).isEmpty();
        file.edit().putBoolean("console_port_1", false).putBoolean("auto_console", false).commit();
        hold.settings();
        assertThat(evening(hold, 5_000)).containsExactly(game(false));
        assertThat(file.contains("applied_1")).isFalse();
    }

    @Test public final void withoutTheHalTheGameMenuIsAnswered() {
        start(BASIC_HFR);
        Vendor.up = false;
        Vendor.die(false);
        run(100);
        List<Integer> out = new ArrayList<>();
        GameDoors.set(gameMenu, GameDoors.SPEED, TOP_HFR, 1, out::add);
        run(8_000);
        assertThat(out).containsExactly(GameDoors.NOTHING);
    }
}
