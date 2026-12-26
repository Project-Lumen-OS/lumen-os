// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import org.lumen.aipq.StyleTable;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.TvEvents;
import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.AppStore;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.system.FirstSetup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The game mode of a gmpf projector's process: its one {@link GameWrites} on the thread "lumen-hal" with the steps of its family, and
 * the game mode that goes on and off by itself. Its stock leaves a console alone, so {@link GameHold} starts the game mode for one;
 * {@link GameSession} ends one that runs without a reason, as the stock player does; {@link GameKeep} gives the user's own values back
 * after a start of the vendor.
 */
public final class GmpfGame {
    private static final String TAG = "LumenGame";
    /** The vendor's focus events of an auto keystone or a fit to a screen: the keystone may be another one after them. */
    private static final int KEYSTONE_FIRST = 105, KEYSTONE_LAST = 118, KEYSTONE_CURTAIN = 120;

    private static GameWrites sWrites;
    private static volatile GameHold sHold;
    private static volatile GameTypeAuto.Store sTypes;

    private GmpfGame() {}

    public static synchronized GameWrites writes(Context c) {
        final Context app = c.getApplicationContext();
        if (sWrites == null) sWrites = new GameWrites(new Lane(app), Family.gameSteps(), (style, port) -> StyleTable.of(app, Family.model()).values(style, port));
        return sWrites;
    }

    /** App start, once, on a unit with the game mode. No HAL call here. */
    public static void install(Context c) {
        if (sHold != null) return;
        final Context app = c.getApplicationContext();
        keeps(app);
        sTypes = new GameTypePrefs(app);
        final GameWrites writes = writes(app);
        final GameThread thread = new GameThread();
        final GamePrefs prefs = new GamePrefs(app);
        final GameHold hold = new GameHold(writes.lane(), thread, prefs, new Consoles(app), awake(app));
        final GameSession session = new GameSession(writes.lane(), thread, new GameSession.Host() {
            @Override public GamePeer peer(int port) { return GamePeers.behind(app, port); }

            @Override public GameSession.Starts starts() { return GameSession.Starts.NOBODY; }

            @Override public boolean leads() { return hold.leads(); }

            @Override public String before(GameHal h, int port) { return GameTypeAuto.once(h, sTypes, port); }
        });
        InputWindow.get().addListener(port -> {
            hold.shown(port);
            session.shown(port);
        });
        TvEvents.add((type, msg) -> {
            hold.onTvEvent(type, msg);
            session.onTvEvent(type, msg);
        });
        Hal.addFocusEventListener((type, value) -> {
            if (type >= KEYSTONE_FIRST && type <= KEYSTONE_LAST || type == KEYSTONE_CURTAIN) GamePrefs.keystoneChanged(app, "focus event " + type);
        });
        AppStore.add(new ConsoleRows(prefs, hold::settings));
        sHold = hold;
    }

    /** What the game mode gets back after a start of the vendor, and where the user's own values of it are. */
    public static void keeps(Context app) {
        GameHdr.install(new GameHdrPrefs(app));
        GamePicturePrefs.install(app);
        if (Family.gameSteps().ownValues) GamePicturePrefs.installOwn(app);
        TvEvents.add(new GameKeep(writes(app), h -> "held levels: " + ((GmpfGameHal) h).levelsBack())::onTvEvent);
    }

    public static void screen(boolean on) {
        GameHold hold = sHold;
        if (hold != null) hold.screen(on);
    }

    /** A CEC device came or went. */
    static void devicesChanged() {
        GameHold hold = sHold;
        if (hold != null) hold.devicesChanged();
    }

    /** HAL thread: the vendor has taken the game mode that the user chose for the input on the window. It is final: no move to Auto. */
    public static void chosen(GameHal h, int mode) {
        GameHold hold = sHold;
        if (hold == null) return;
        try {
            GameTypeAuto.userChose(sTypes, h.currentInputSource());
        } catch (Exception e) {
            Log.w(TAG, "the user's game mode: " + e);
        }
        hold.chosen(mode);
    }

    private static boolean awake(Context app) {
        PowerManager pm = app.getSystemService(PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    /** {@link GameHold} in the app: who stands behind an input, and what the user is told. */
    private static final class Consoles implements GameHold.Host {
        private final Context app;

        Consoles(Context app) { this.app = app; }

        @Override public GamePeer peer(int port) { return GamePeers.behind(app, port); }

        @Override public boolean ready() { return FirstSetup.done(app); }

        @Override public String before(GameHal h, int port) { return GameTypeAuto.once(h, sTypes, port); }

        @Override public void topSpeed(int port, IntConsumer done) { writes(app).speed(from -> GameState.TOP_HFR, port, (h, back) -> done.accept(back)); }

        /** The title says that the game mode is on; the console, the frame rate and the rest are chips below it. */
        @Override public void started(GameHold.Cue c) {
            final List<String> chips = new ArrayList<>();
            if (c.console != null) chips.add(c.console);
            chips.add(app.getString(R.string.game_chip_low_latency));
            int hz = Math.round(c.rateCenti / 100f);
            if (hz >= 110) chips.add(app.getString(R.string.game_chip_hz, hz));
            if (c.allm) chips.add(app.getString(R.string.game_chip_allm));
            if (c.topSpeed) chips.add(app.getString(R.string.game_chip_top_speed));
            final String title = app.getString(R.string.game_cue_title);
            Ui.main().post(() -> {
                boolean open = OverlayHost.get(app).current() != null;             // a panel is open: it stays free
                if (open) Notify.show(app, title, TextUtils.join(" \u00b7 ", chips));
                else PlayCueView.show(app, title, chips);
                Log.i(TAG, "told the user " + (open ? "in a notice" : "in the cue") + ": " + chips);
            });
        }

        @Override public void over() { Ui.main().post(PlayCueView::hide); }

        @Override public void refused() { Notify.show(app, app.getString(R.string.game_unavailable)); }

        @Override public void changed() { Ui.main().post(QuickPanel::refreshIfShowing); }
    }

    private static final class Lane implements GameLane {
        private final Context app;

        Lane(Context app) { this.app = app; }

        @Override public void post(String what, long ms, Job job, Runnable lost) {
            boolean queued = Hal.runDelayed((g, g2) -> {
                try {
                    job.run(new GmpfGameHal(app, g, g2));
                } catch (Exception e) {
                    log(what + ": " + e);
                    lost.run();
                }
            }, ms, lost);
            if (!queued) lost.run();
        }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void log(String line) { Log.i(TAG, line); }

        @Override public void moved() { ProjectorMenu.moved(); }
    }
}
