// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.aipq.StyleTable;
import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.projector.game.AutoRule;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameHdr;
import org.lumen.projector.game.GameHdrPrefs;
import org.lumen.projector.game.GameKeep;
import org.lumen.projector.game.GameLane;
import org.lumen.projector.game.GamePeer;
import org.lumen.projector.game.GamePeers;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.game.GamePicturePrefs;
import org.lumen.projector.game.GameSession;
import org.lumen.projector.game.GameThread;
import org.lumen.projector.game.GameWrites;
import org.lumen.projector.panel.GamePictureFreePrefs;
import org.lumen.projector.panel.ProjectorMenu;

/**
 * The game mode of an MT9681 projector's process: its one {@link GameWrites} on the thread "lumen-hal", the game mode that goes on
 * and off by itself as in its stock player ({@link GameSession}: TV 4, DM 77, DM 148, TV 130, TV 131, then DM 76 and DM 146(0) for a
 * start, DM 146(1) for an end), and what it gets back after every start ({@link GameKeep}): VRR and the style of the game picture, the
 * levels that a removed option still holds ({@link Mt9681GamePicture}), the user's original frame ({@link GameFrameRate}) and the user's
 * HDR pick. The last two only on a model whose stock menu has the game mode.
 */
final class Mt9681Game {
    private static final String TAG = "LumenGame";
    private static GameWrites sWrites;
    private static volatile GameSession sSession;
    private static volatile GameKeep sKeep;

    private Mt9681Game() {}

    static synchronized GameWrites writes(Context c) {
        final Context app = c.getApplicationContext();
        if (sWrites == null) sWrites = new GameWrites(new Lane(), Mt9681GameSteps.steps(), (style, port) -> StyleTable.of(app, Unit.model()).values(style, port));
        return sWrites;
    }

    /** Process start, once. No HAL call here. */
    static void install(Context c) {
        final Context app = c.getApplicationContext();
        GameHdr.install(new GameHdrPrefs(app));
        // the removed option Allow picture mode in game mode: its file goes, the levels it held come back
        GamePictureFreePrefs.forget(app);
        GamePicturePrefs.install(app);
        GamePicturePrefs.installOwn(app);
        final GameWrites writes = writes(app);
        GameFrameRate.log(s -> Log.i(TAG, s));
        if (sSession != null || !Mt9681Features.featuresOf(Unit.model()).contains(FeatureId.GAME_MODE)) return;
        final GameKeep keep = new GameKeep(writes, h -> "held levels: " + levels((Gmpf) h), h -> "original frame: " + frame(h));
        final GameSession session = new GameSession(writes.lane(), new GameThread(), new GameSession.Host() {
            @Override public GamePeer peer(int port) { return GamePeers.behind(app, port); }

            @Override public GameSession.Starts starts() { return GameSession.Starts.EVENTS; }

            /** The user's own original frame is looked at before the game picture is there. */
            @Override public boolean start(GameHal h, int option) throws Exception {
                frame(h);
                return GameSession.Host.super.start(h, option);
            }

            @Override public void switched(AutoRule.Answer a, GamePeer peer, boolean chosen) {
                if (a.on) keep.started();
            }
        });
        InputWindow.get().addListener(session::shown);
        sKeep = keep;
        sSession = session;
    }

    /** A TV event (lumen-hdmi TvEvents). */
    static void onTvEvent(int type, String msg) {
        GameSession session = sSession;
        if (session == null) return;
        session.onTvEvent(type, msg);
        sKeep.onTvEvent(type, msg);
    }

    /** Nothing is read without a held level. */
    private static String levels(Gmpf g) throws Exception {
        if (!GamePicture.busy()) return "nothing held";
        return GamePicture.restore(g, g::pictureMode, Mt9681GamePicture.latency(g, g, Mt9681Features.featuresOf(Unit.model())));
    }

    private static String frame(GameHal h) {
        Gmpf g = (Gmpf) h;
        return GameFrameRate.look(g, g, g, GameFrameRate.rows(Unit.model()));
    }

    private static final class Lane implements GameLane {
        @Override public void post(String what, long ms, Job job, Runnable lost) {
            HalThread.postDelayed(what, g -> {
                try {
                    job.run(g);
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
