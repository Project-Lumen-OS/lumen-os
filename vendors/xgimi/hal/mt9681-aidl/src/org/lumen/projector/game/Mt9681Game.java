// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.aipq.StyleTable;
import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.GameGmpf;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.ModelRows;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.AppStore;
import org.lumen.projector.panel.GamePictureFreePrefs;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.system.FirstSetup;

import java.util.function.IntConsumer;

/**
 * The game mode of an MT9681 projector's process: its one {@link GameWrites} on the thread "lumen-hal", the game mode that goes on
 * and off by itself as in its stock player ({@link GameSession}: TV 4, DM 77, DM 148, TV 130, TV 131, then DM 76 and DM 146(0) for a
 * start, DM 146(1) for an end), what a console gets where the user wants it ({@link GameHold}: off as it comes, because this stock has an
 * Auto of its own; while it is on, or the input is marked, it starts the game mode and not the rule of the stock), and what it gets back after every start ({@link GameKeep}): VRR and the style of the game picture, the
 * levels that a removed option still holds ({@link Mt9681GamePicture}), the user's original frame ({@link GameFrameRate}) and the user's
 * HDR pick. The last two only on a model whose stock menu has the game mode.
 */
public final class Mt9681Game {
    private static final String TAG = "LumenGame";
    private static GameWrites sWrites;
    private static volatile GameSession sSession;
    private static volatile GameHold sHold;
    private static volatile GameKeep sKeep;

    private Mt9681Game() {}

    public static synchronized GameWrites writes(Context c) {
        final Context app = c.getApplicationContext();
        if (sWrites == null) sWrites = new GameWrites(new Lane(), Mt9681GameSteps.steps(), (style, port) -> StyleTable.of(app, Unit.model()).values(style, port));
        return sWrites;
    }

    /** Process start, once. No HAL call here. */
    public static void install(Context c) {
        final Context app = c.getApplicationContext();
        GameHdr.install(new GameHdrPrefs(app));
        // the removed option Allow picture mode in game mode: its file goes, the levels it held come back
        GamePictureFreePrefs.forget(app);
        GamePicturePrefs.install(app);
        GamePicturePrefs.installOwn(app);
        final GameWrites writes = writes(app);
        GameFrameRate.log(s -> Log.i(TAG, s));
        if (sSession != null || !ModelRows.of(Unit.model()).contains(FeatureId.GAME_MODE)) return;
        final GameKeep keep = new GameKeep(writes, h -> "held levels: " + levels((GameGmpf) h), h -> "original frame: " + frame(h));
        final GameThread thread = new GameThread();
        final GamePrefs prefs = new GamePrefs(app, false);
        final PowerManager pm = app.getSystemService(PowerManager.class);
        final GameHold hold = new GameHold(writes.lane(), thread, prefs, new Consoles(app, keep), pm == null || pm.isInteractive());
        final GameSession session = new GameSession(writes.lane(), thread, new GameSession.Host() {
            @Override public GamePeer peer(int port) { return GamePeers.behind(app, port); }

            @Override public GameSession.Starts starts() { return hold.starts() ? GameSession.Starts.NOBODY : GameSession.Starts.EVENTS; }

            @Override public boolean leads() { return hold.leads(); }

            /** The user's own original frame is looked at before the game picture is there. */
            @Override public boolean start(GameHal h, int option) throws Exception {
                frame(h);
                return GameSession.Host.super.start(h, option);
            }

            @Override public void switched(AutoRule.Answer a, GamePeer peer, boolean chosen) {
                if (a.on) keep.started();
            }
        });
        InputWindow.get().addListener(port -> {
            hold.shown(port);
            session.shown(port);
        });
        AppStore.add(new ConsoleRows(prefs, hold::settings));
        sKeep = keep;
        sHold = hold;
        sSession = session;
    }

    public static void screen(boolean on) {
        GameHold hold = sHold;
        if (hold != null) hold.screen(on);
    }

    /** The vendor has taken the game mode that the user chose for the input on the window. */
    public static void chosen(int mode) {
        GameHold hold = sHold;
        if (hold != null) hold.chosen(mode);
    }

    /** A TV event (lumen-hdmi TvEvents). */
    public static void onTvEvent(int type, String msg) {
        GameSession session = sSession;
        if (session == null) return;
        sHold.onTvEvent(type, msg);
        session.onTvEvent(type, msg);
        sKeep.onTvEvent(type, msg);
    }

    /** Nothing is read without a held level. */
    private static String levels(GameGmpf g) throws Exception {
        if (!GamePicture.busy()) return "nothing held";
        return GamePicture.restore(g, g::pictureMode, Mt9681GamePicture.latency(g, g, ModelRows.of(Unit.model())));
    }

    private static String frame(GameHal h) {
        GameGmpf g = (GameGmpf) h;
        return GameFrameRate.look(g.hdmi, g, g, GameFrameRate.rows(Unit.model()));
    }

    /** {@link GameHold} in the app. A start is shown by the menu alone: this app has no card over a game. */
    private static final class Consoles implements GameHold.Host {
        private final Context app;
        private final GameKeep keep;

        Consoles(Context app, GameKeep keep) {
            this.app = app;
            this.keep = keep;
        }

        @Override public GamePeer peer(int port) { return GamePeers.behind(app, port); }

        @Override public boolean ready() { return FirstSetup.done(app); }

        /** The user's own original frame is looked at before the game picture is there. */
        @Override public String before(GameHal h, int port) {
            frame(h);
            return null;
        }

        @Override public void topSpeed(int port, IntConsumer done) { writes(app).speed(from -> GameState.TOP_HFR, port, (h, back) -> done.accept(back)); }

        @Override public void started(GameHold.Cue c) { Log.i(TAG, "game mode on for " + c.console); }

        @Override public void over() {}

        @Override public void refused() {}

        @Override public void changed() {
            keep.started();
            ProjectorMenu.moved();
        }
    }

    private static final class Lane implements GameLane {
        @Override public void post(String what, long ms, Job job, Runnable lost) {
            HalThread.postDelayed(what, g -> {
                try {
                    job.run(g.game);
                } catch (Exception e) {
                    log(what + ": " + e);
                    lost.run();
                }
            }, ms);
        }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void log(String line) { Log.i(TAG, line); }

        @Override public void moved() { ProjectorMenu.moved(); }
    }
}
