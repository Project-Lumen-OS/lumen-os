// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Hal;
import org.lumen.projector.game.GmpfGameType;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.ui.Notify;

import java.util.function.Consumer;

/** Game mode, game speed and ALLM. */
final class HbGameRows extends GmpfRows {
    private static final long GAME_OPTION_WAIT_MS = 6_000, GAME_OPTION_POLL_MS = 100, TOP_SPEED_POLL_MS = 300;

    HbGameRows(GmpfFeatures menu) { super(menu); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        switch (f) {
            case GAME_MODE: {
                final Integer mode = GmpfTables.GAME_MODE.wire(v);
                if (mode == null) return false;
                menu.write(f, "game mode " + v, (g, g2) -> onHdmi(g, "game mode") ? setGameMode(mode, g, g2) : HDMI_ONLY, cb);
                return true;
            }
            case GAME_SPEED: {
                final Integer speed = stock.speeds().wire(v);
                if (speed == null) return false;
                menu.write(f, "game speed " + v, (g, g2) -> onHdmi(g, "game speed") ? setGameSpeed(GameModeOption.fromWire(speed), g) : HDMI_ONLY, cb);
                return true;
            }
            case GAME_ALLM: {
                final Integer w = GmpfTables.ALLM.wire(v);
                if (w == null) return false;
                menu.write(f, "allm " + v, (g, g2) -> {
                    if (!onHdmi(g, "allm")) return HDMI_ONLY;
                    g2.setAllmAutoSwitch(w == 1);                               // TV 129
                    return null;
                }, cb);
                return true;
            }
            default:
                return false;
        }
    }

    /** HAL thread: stock gmuiapi setGameMode: 0 = 147 manual + 146 off, 1 = 76 again + 147 manual + 146 on, 2 = 147 auto. */
    private Result setGameMode(int i, GmpfClient g, Gmpf2Client g2) throws Exception {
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
        if (!ok) throw new IllegalStateException("147 / 146 returned false");
        GmpfGameType.userChose(g);                                    // the user's choice: no move to Auto on this input
        prefs.edit().putInt(QuickPanel.KEY_GAME_MODE, i).apply();
        menu.pending.mode(i);
        return null;
    }

    /** HAL thread: DISPLAY 76; false is a success only when 77 reads it within 6 s; top speed then sends 38(0). */
    private Result setGameSpeed(GameModeOption o, GmpfClient g) throws Exception {
        boolean r = g.setGameModeOption(o);
        GameModeOption now = g.getGameModeOption();
        if (!r && now != o) {
            long end = SystemClock.uptimeMillis() + GAME_OPTION_WAIT_MS;
            while (now != o && SystemClock.uptimeMillis() < end) {
                SystemClock.sleep(GAME_OPTION_POLL_MS);
                try { now = g.getGameModeOption(); } catch (Throwable t) { Log.w(TAG, "77: " + t); }
            }
            if (now != o) throw new IllegalStateException("76 -> false, 77 reads " + now);
        }
        menu.pending.speed(o.wire);
        if (o.isTopSpeed()) topSpeedKeystone(o, SystemClock.uptimeMillis() + GamePending.WAIT_MS);
        return null;
    }

    /** DISPLAY 38(0) for top speed once 77 reads it (re-polled every 300 ms, never blocking the HAL thread). */
    private void topSpeedKeystone(GameModeOption o, long deadline) {
        Hal.runDelayed((g, g2) -> {
            GameModeOption now = g.getGameModeOption();
            if (now == o) {
                g.resetKeystoneForTopSpeedGame();
                Ui.main().post(() -> Notify.show(app, app.getString(R.string.panel_speed_top_note)));
            } else if (SystemClock.uptimeMillis() < deadline) {
                topSpeedKeystone(o, deadline);
            } else {
                Log.w(TAG, "38(0) skipped: 77 still reads " + now + " instead of " + o);
            }
        }, TOP_SPEED_POLL_MS);
    }
}
