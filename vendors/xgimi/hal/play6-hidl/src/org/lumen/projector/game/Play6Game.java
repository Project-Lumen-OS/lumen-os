// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.projector.Hal;
import org.lumen.projector.Play6Modules;
import org.lumen.projector.R;
import org.lumen.projector.panel.AppStore;
import org.lumen.projector.ui.Notify;

/**
 * The game mode of the Play 6 on Auto ({@link GameSession}). Its stock player starts and ends it by the CEC name of the device alone,
 * and the vendor does nothing by itself, so every question may do both: a console runs the game mode (IGmpf2 35(0), which also
 * switches the picture to Game), any other device ends it. The vendor has no switch by ALLM. With the identity guard of IGmpf2 closed
 * nothing is sent. An input that the user marked ("This input is a console") counts as one with a console on Auto, whatever its name.
 *
 * What it does by itself it says: "Game mode on" with the name of the console, and "Game mode off" after that one alone. A choice of
 * the user shows no notice, the menu shows it.
 */
public final class Play6Game {
    private static final String TAG = "LumenGame";
    /** This projector's one HDMI input, whatever number the HDMI app has for it (IGmpf 696 SOURCE_HDMI1). */
    private static final int HDMI = 1;
    /** A device that came gets its name within this time. */
    private static final long SETTLE_MS = 1_500;
    /** An old version's note that the input went to Auto once. */
    private static final String OLD_AUTO_ONCE = "game_auto_default";

    private static volatile GameSession sSession;
    private static volatile GameTypeAuto.Store sTypes;
    private static volatile GamePrefs sPrefs;
    /** The last notice was "Game mode on". */
    private static volatile boolean sToldOn;

    private Play6Game() {}

    /** The start gate, before the HAL connects. No HAL call here. */
    public static void install(Context c) {
        final Context app = c.getApplicationContext();
        GameTypePrefs types = new GameTypePrefs(app);
        if (!types.done(HDMI) && Play6Modules.prefs(app).getBoolean(OLD_AUTO_ONCE, false)) types.save(HDMI, true, 0);
        sTypes = types;
        sPrefs = new GamePrefs(app);
        AppStore.add(new ConsoleRows(sPrefs, Play6Game::markChanged));
        sSession = new GameSession(new Lane(), new GameThread(), new GameSession.Host() {
            @Override public GamePeer peer(int port) {
                GamePeer found = GamePeers.behindTheInput(app);
                return marked() && !found.isConsole() ? GamePeer.console(null, null, "marked", "marked as a console by the user") : found;
            }

            @Override public GameSession.Starts starts() { return GameSession.Starts.ALWAYS; }

            @Override public long after() { return SETTLE_MS; }

            @Override public String before(GameHal h, int port) { return GameTypeAuto.once(h, types, port); }

            @Override public boolean start(GameHal h, int option) throws Exception { return h.gameStateSet(true); }

            @Override public void switched(AutoRule.Answer a, GamePeer peer, boolean chosen) {
                if (a.took) tell(app, a.on, peer, chosen);
            }
        });
    }

    /** After every decision of the input window: HDMI is on it or not. Any thread. */
    public static void shown(boolean hdmi) { sSession.shown(hdmi ? HDMI : 0); }

    /** A CEC device came, went or got its name. Any thread. */
    public static void devicesChanged() { sSession.devicesChanged(); }

    /** HAL thread: the vendor has taken the game mode that the user chose. It is final: no move to Auto by Lumen later. */
    public static void chosen(int mode) {
        GameTypeAuto.userChose(sTypes, HDMI);
        if (mode == GameState.AUTO) sSession.chosen();
        else sToldOn = false;
    }

    private static boolean marked() { return sPrefs.marked(InputWindow.get().session()); }

    /** The user marked the input on the window, or took the mark away. A marked one goes to Auto, and the rule is asked at once. */
    private static void markChanged() {
        new Lane().post("console mark", 0, h -> {
            GameState now = h.gameNow();
            if (marked() && now != null && !now.auto && h.currentInputSource() == HDMI && !h.gameTypeSet(true)) return;
            GameTypeAuto.userChose(sTypes, HDMI);
            sSession.chosen();
        }, () -> { });
    }

    private static void tell(Context app, boolean on, GamePeer peer, boolean chosen) {
        boolean told = sToldOn;
        sToldOn = on && (told || !chosen);
        if (chosen || told == on) return;
        if (on) Notify.show(app, app.getString(R.string.p6_game_on), peer.name);
        else Notify.show(app, app.getString(R.string.p6_game_off));
    }

    private static final class Lane implements GameLane {
        @Override public void post(String what, long ms, Job job, Runnable lost) {
            boolean queued = Hal.runDelayed((g, g2) -> {
                if (!g2.isIdentityOpen()) { lost.run(); return; }
                try {
                    job.run(new Play6GameHal(g, g2));
                } catch (Exception e) {
                    log(what + ": " + e);
                    lost.run();
                }
            }, ms, lost);
            if (!queued) lost.run();
        }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void log(String line) { Log.i(TAG, line); }
    }
}
