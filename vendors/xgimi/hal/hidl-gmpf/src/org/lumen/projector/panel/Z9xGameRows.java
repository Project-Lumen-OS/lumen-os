// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Hal;
import org.lumen.projector.game.GmpfGameType;
import org.lumen.projector.Ui;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.ui.Notify;

import java.util.function.Consumer;

import static org.lumen.projector.utils.KstFrames.isFullFrame;

/** Game mode, game speed (top speed asks first) and ALLM. */
final class Z9xGameRows extends GmpfRows {
    private static final long TOP_SPEED_POLL_MS = 300, OPTION_WAIT_MS = 6_000, OPTION_POLL_MS = 100;

    Z9xGameRows(GmpfFeatures menu) { super(menu); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        switch (f) {
            case GAME_MODE: return setGameMode(f, v, cb);
            case GAME_SPEED: return setGameSpeed(f, v, confirmed, cb);
            case GAME_ALLM: {
                final Integer w = GmpfTables.ALLM.wire(v);
                if (w == null) return false;
                menu.write(f, "IGmpf2 312 allm " + v, (g, g2) -> {
                    if (!onHdmi(g, "312")) return HDMI_ONLY;
                    g2.setAllmAutoSwitch(w == 1);
                    return null;
                }, cb);
                return true;
            }
            default:
                return false;
        }
    }

    /** 0 off = 56(0) + 57(1); 1 on = 648(current) + 56(0) + 57(0); 2 auto = 56(1). */
    private boolean setGameMode(FeatureId f, String v, Consumer<Result> cb) {
        final Integer i = GmpfTables.GAME_MODE.wire(v);
        if (i == null) return false;
        menu.write(f, "game mode " + v, (g, g2) -> {
            if (i != 0) {                                                         // stock order: Dolby Vision, 3D, then HDMI
                if (g.getHdrType() == GmpfClient.HDR_DOLBY_VISION) return Result.refusedWith(Note.titledBy("panel_game_mode", "game_blocked_dv"), null);
                if (threeD(g)) return Result.refusedWith(Note.titledBy("panel_game_mode", "panel_boost_3d"), null);
            }
            if (!onHdmi(g, "game mode")) return HDMI_ONLY;
            boolean ok;
            if (i == 0) {
                ok = g2.setGameModeType(GameModeType.MANUAL);
                ok &= g2.setGameModeState(false);
            } else if (i == 1) {
                GameModeOption o = g.getGameModeOption();
                if (o != null) g.setGameModeOption(o);
                ok = g2.setGameModeType(GameModeType.MANUAL);
                ok &= g2.setGameModeState(true);
            } else {
                ok = g2.setGameModeType(GameModeType.AUTO);
            }
            if (!ok) throw new IllegalStateException("56 / 57 returned false");
            GmpfGameType.userChose(g);                                // the user's choice: no move to Auto on this input
            prefs.edit().putInt(QuickPanel.KEY_GAME_MODE, i).apply();
            menu.pending.mode(i);
            return null;
        }, cb);
        return true;
    }

    private static boolean threeD(GmpfClient g) throws Exception { return g.getCurrent3DFormat() != 1 || g.is3DTo2DEnabled(); }

    /**
     * Top speed asks first when the keystone is not the full frame (stock), then 648 and, for top speed, 207 once 647 reads
     * it.
     */
    private boolean setGameSpeed(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        Integer w = stock.speeds().wire(v);
        final GameModeOption o = w == null ? null : GameModeOption.fromWire(w);
        if (o == null) return false;
        Snapshot in = menu.last();
        if (in == null) { cb.accept(Result.done(null)); return true; }
        if (confirmed || !o.isTopSpeed() || in.topSpeedRuns()) {
            applyGameSpeed(f, o, cb);
            return true;
        }
        Hal.query((g, g2) -> isFullFrame(g.getKeystonePoints()), full -> {
            if (Boolean.TRUE.equals(full)) applyGameSpeed(f, o, cb);
            else cb.accept(Result.ask(new Confirm("panel_speed_top", "game_top_speed_confirm", "panel_switch"), null));
        });
        return true;
    }

    private void applyGameSpeed(FeatureId f, GameModeOption o, Consumer<Result> cb) {
        Snapshot in = menu.last();
        final boolean modeOn = in != null && in.shownGameMode() == 1;
        menu.write(f, "648 game option " + o, (g, g2) -> {
            if (!onHdmi(g, "648")) return HDMI_ONLY;                     // 207 below would reset the normal picture
            boolean r = g.setGameModeOption(o);
            if (PanelRules.resendGameState(r, modeOn)) {
                try { g2.getGameModeProp(); } catch (Throwable t) { Log.d(TAG, "g2 55 before 57: " + t); }
                boolean r57 = false;
                try { r57 = g2.setGameModeState(true); } catch (Throwable t) { Log.w(TAG, "g2 57(0): " + t); }
                Log.i(TAG, "57(0) after 648 -> " + r57);
            }
            GameModeOption now = g.getGameModeOption();
            Log.i(TAG, "648(" + o + ") -> " + r + ", 647 reads " + now);
            if (!r && now != o) {
                now = waitGameOption(g, o);
                if (now != o) throw new IllegalStateException("648 -> false, 647 reads " + now);
            }
            menu.pending.speed(o.wire);
            if (o.isTopSpeed()) topSpeedKeystone(o, SystemClock.uptimeMillis() + GamePending.WAIT_MS);
            return null;
        }, cb);
    }

    /** 647 until it reads {@code want} or the wait is over. */
    private static GameModeOption waitGameOption(GmpfClient g, GameModeOption want) {
        long end = SystemClock.uptimeMillis() + OPTION_WAIT_MS;
        GameModeOption now = null;
        while (true) {
            try { now = g.getGameModeOption(); } catch (Throwable t) { Log.w(TAG, "647: " + t); }
            if (now == want || SystemClock.uptimeMillis() >= end) return now;
            SystemClock.sleep(OPTION_POLL_MS);
        }
    }

    /** 207 for top speed once 647 reads it (re-polled every 300 ms on the HAL thread, never blocking it). */
    private void topSpeedKeystone(GameModeOption o, long deadline) {
        Hal.runDelayed((g, g2) -> {
            GameModeOption now = g.getGameModeOption();
            if (now == o) {
                g.resetKeystoneForTopSpeedGame();
                Log.i(TAG, "207 after 647 reads " + o);
                Ui.main().post(() -> Notify.show(app, text("panel_speed_top_note")));
            } else if (SystemClock.uptimeMillis() < deadline) {
                topSpeedKeystone(o, deadline);
            } else {
                Log.w(TAG, "207 skipped: 647 still reads " + now + " instead of " + o);
            }
        }, TOP_SPEED_POLL_MS);
    }
}
