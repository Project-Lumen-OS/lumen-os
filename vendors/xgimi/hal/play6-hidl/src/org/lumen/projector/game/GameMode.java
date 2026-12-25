// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.util.Log;

import org.lumen.hdmiports.GameDevices;
import org.lumen.projector.Family;
import org.lumen.projector.Play6Modules;
import org.lumen.projector.R;
import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.ui.Notify;

import java.util.ArrayList;
import java.util.List;

/**
 * Game mode Off / On / Auto of the XGIMI Play 6 on HDMI (design notes 1.5, corrected by
 * stock analysis 3; the HAL check Note C: this is the "game-mode path", the only place
 * that may send IGmpf 648). For stock the Play 6 (ro.board.platform mt5889) is a GMPF2 platform: gmuiapi
 * GmDeviceInfo.isGMPF2() is false only for maxim, m7221, mst918, monaco, maserati, mainz, mst628, mst638 and
 * tl1, so stock DisplayManager.setGameMode never calls IGmpf 667 for game mode here (the t14 667(0,4) was
 * refused by the vendor: "Independent Game mode should NOT use this API"). IGmpf2 35 setGameModeState(0)
 * itself switches the picture to Game (666 reads 4) and 35(1) gives the source's own picture back.
 *
 * Stock calls (gmuiapi DisplayManager.setGameMode), sent only while HDMI is the current source (IGmpf 696
 * reads 1; the vendor keeps type, state and option per source):
 *  - On:   648(the value 647 reports), IGmpf2 34(0) manual, IGmpf2 35(0) open;
 *  - Off:  IGmpf2 34(0), IGmpf2 35(1) closed;
 *  - Auto: IGmpf2 34(1), then the console check (lumen-hdmiports GameDevice): a console -> 35(0), any other
 *          device -> 35(1). Stock's HDMI player makes the same decision by name after signal lock; the vendor
 *          does nothing by itself in Auto. Auto is the default (the vendor's and, once per data, ours: a type
 *          left on manual by t14 goes back to Auto at the first HDMI session, the shared move of core
 *          game/GameTypeAuto that the gmpf families run per input; a choice made in the panel is final).
 * Read back: IGmpf2 33 (IDisplayType GameModeProp_st, core game/GameState). The latency option (648 / 637) is not
 * offered by the panel, so 637 is not used. IGmpf2 is all or nothing (plan 2.1): with the identity guard closed
 * nothing is sent at all. p6-hal only (inside a Hal task of the quick panel after its HDMI check, or from
 * source/Play6Hdmi at an HDMI session start and after a CEC device change).
 *
 * Notices (t18, the shared capsule ui/Notify): when Auto's own console check (from Play6Hdmi, not the panel)
 * opens the state, "Game mode on" with the console's CEC name below it when known ("PlayStation 5"); when it
 * closes the state again because the console has gone, "Game mode off", but only after that "on" notice. Only
 * a 35 call that returned true counts, so a check that finds the state already right (at boot, at each HDMI
 * session start with the same console, after a CEC event) shows nothing. A change made in the panel (On, Off,
 * or Auto chosen there) shows no notice, since the panel shows the value; On or Off there also ends the
 * pairing, so a later Auto "off" stays silent. The two notices alternate, so neither repeats.
 */
public final class GameMode {
    private static final String TAG = "LumenGame";
    /** Device-protected flag (Play6Modules.PREFS) of the builds before the shared move: the HDMI type went to Auto once (t15). */
    private static final String K_AUTO_DEFAULT = "game_auto_default";
    /** The Play 6's one HDMI input (696 SOURCE_HDMI1) in the shared move's per input flag. */
    private static final int HDMI = 1;
    /**
     * p6-hal (t18): the "Game mode on" notice was the last game notice and the state has not been closed or
     * set in the panel since; the "Game mode off" notice needs it. Not kept across a restart.
     */
    private static boolean sOnNotice;

    private GameMode() {}

    /**
     * Sets game mode {@code mode} (GameState OFF / ON / AUTO) for the current source, which the caller checked to be
     * HDMI. Returns false when nothing was sent (the IGmpf2 guard is closed). Throws when a call of the
     * sequence failed (the caller shows "Could not do that").
     */
    public static boolean set(Context app, Play6Gmpf g, Play6Gmpf2 g2, int mode) throws Exception {
        if (!g2.isIdentityOpen()) {
            Log.w(TAG, "game mode " + mode + " not sent: IGmpf2 guard closed");
            return false;
        }
        switch (mode) {
            case GameState.ON: {
                sOnNotice = false;                                    // the user took over
                boolean r648 = g.applyGameModeOption();               // 648(647)
                boolean r34 = g2.setGameModeType(GameModeType.MANUAL);                  // IGmpf2 34(0) manual
                boolean r35 = g2.setGameModeState(true);              // IGmpf2 35(0) open
                Log.i(TAG, "on: 648 -> " + r648 + ", 34(0) -> " + r34 + ", 35(0) -> " + r35);
                break;
            }
            case GameState.OFF: {
                sOnNotice = false;
                boolean r34 = g2.setGameModeType(GameModeType.MANUAL);                  // IGmpf2 34(0)
                boolean r35 = g2.setGameModeState(false);             // IGmpf2 35(1) closed
                Log.i(TAG, "off: 34(0) -> " + r34 + ", 35(1) -> " + r35);
                break;
            }
            case GameState.AUTO: {
                boolean r34 = g2.setGameModeType(GameModeType.AUTO);                  // IGmpf2 34(1)
                Log.i(TAG, "auto: 34(1) -> " + r34);
                autoState(app, g2, read33(g2), "Auto chosen", false);      // the panel's change: no notice
                break;
            }
            default:
                return false;
        }
        GameTypeAuto.userChose(typeStore(app), HDMI);                  // the user's choice: no move to Auto later
        return true;
    }

    /**
     * source/Play6Hdmi on p6-hal: HDMI became (or still is) the current source, or a CEC device changed.
     * Once per data the HDMI type goes to Auto; then, in Auto, the console check sets the state.
     */
    public static void onHdmiShown(Context app, Play6Gmpf g, Play6Gmpf2 g2, String why) {
        try {
            if (!g2.isIdentityOpen()) return;
            if (g.getCurrentInputSource() != Play6Gmpf.SOURCE_HDMI1) {               // 696
                Log.i(TAG, "HDMI not the current source (" + why + "): game mode left alone");
                return;
            }
            GameState now = read33(g2);
            if (now == null) return;
            GameTypeAuto.Store st = typeStore(app);
            if (Family.GAME_TYPE_AUTO_ONCE && GameTypeAuto.pending(st, HDMI)) {
                Log.i(TAG, "default Auto (once): 33 was " + now + ": " + GameTypeAuto.once(typeVendor(g2), st, HDMI));
                now = read33(g2);
                if (now == null) return;
            }
            if (now.auto) autoState(app, g2, now, why, true);
        } catch (Throwable t) {
            Log.w(TAG, "HDMI game check (" + why + "): " + t);
        }
    }

    /**
     * Auto: a console -> 35(0), else 35(1); sent only when 33's state differs. {@code notice}: Auto's own check
     * (Play6Hdmi), which may show the t18 notice; false for the panel's "Auto chosen". p6-hal.
     */
    private static void autoState(Context app, Play6Gmpf2 g2, GameState now, String why, boolean notice) throws Exception {
        List<HdmiDeviceInfo> devices = devices(app);
        GameDevices.Console console = GameDevices.find(devices, GameDevices.ANY_PORT);   // the Play 6 has one HDMI input
        String line = "auto (" + why + "): " + (console != null ? "console " + console : "no console among " + names(devices));
        if (console == null && !GameDevices.settled(devices, GameDevices.ANY_PORT)) {
            Log.i(TAG, line + ", names not settled: state left, checked again at the rename");
            return;
        }
        boolean open = console != null;
        if (now != null && now.running == open) {
            Log.i(TAG, line + ", state already right");
            return;
        }
        boolean r = g2.setGameModeState(open);                                      // IGmpf2 35(0 / 1)
        Log.i(TAG, line + " -> 35(" + (open ? 0 : 1) + ") -> " + r);
        if (r) notice(app, open, open ? console.name : null, notice);
    }

    /**
     * The framework's CEC devices, and the copies the CEC child inputs of org.lumen.tvinput carry: those get the
     * device's own name with their update (a PS5 first appears as "Playback_1" and is renamed about 0.4 s later).
     */
    private static List<HdmiDeviceInfo> devices(Context app) {
        List<HdmiDeviceInfo> out = new ArrayList<>();
        try {
            HdmiControlManager m = app.getSystemService(HdmiControlManager.class);
            if (m != null) out.addAll(m.getConnectedDevices());
        } catch (Throwable t) {
            Log.w(TAG, "CEC devices: " + t);
        }
        try {
            TvInputManager m = app.getSystemService(TvInputManager.class);
            if (m != null) {
                for (TvInputInfo in : m.getTvInputList()) if (in.getHdmiDeviceInfo() != null) out.add(in.getHdmiDeviceInfo());
            }
        } catch (Throwable t) {
            Log.w(TAG, "TV inputs: " + t);
        }
        return out;
    }

    private static List<String> names(List<HdmiDeviceInfo> devices) {
        List<String> out = new ArrayList<>();
        for (HdmiDeviceInfo d : GameDevices.sources(devices, GameDevices.ANY_PORT)) out.add(GameDevices.describe(d));
        return out;
    }

    /**
     * After a 35 that Auto sent and the vendor accepted (t18): {@code open} -> "Game mode on" (the console's
     * name as the description when known) unless that notice is already the last one; closed -> "Game mode
     * off" only after it. {@code show} false (the panel's Auto): nothing is shown, a close still ends the
     * pairing. p6-hal; Notify posts to the main thread.
     */
    private static void notice(Context app, boolean open, String console, boolean show) {
        if (!open) {
            boolean paired = sOnNotice;
            sOnNotice = false;
            if (!show || !paired) return;
            Log.i(TAG, "notice: game mode off");
            Notify.show(app, app.getString(R.string.p6_game_off));
            return;
        }
        if (!show || sOnNotice) return;
        sOnNotice = true;
        Log.i(TAG, "notice: game mode on" + (console != null ? " (" + console + ")" : ""));
        Notify.show(app, app.getString(R.string.p6_game_on), console);
    }

    /**
     * The flag of the one-time move (core GameTypeAuto, the store of the gmpf families): the t13 flag of a unit that
     * already moved is carried over, so it never moves again.
     */
    private static GameTypeAuto.Store typeStore(Context app) {
        GameTypePrefs s = new GameTypePrefs(app);
        if (!s.done(HDMI) && Play6Modules.prefs(app).getBoolean(K_AUTO_DEFAULT, false)) s.save(HDMI, true, 0);
        return s;
    }

    /** The Play 6 calls of the shared move: 33's type, the row's Auto 34(1); the Play 6 row refuses no Auto. p6-hal. */
    private static GameTypeAuto.Vendor typeVendor(final Play6Gmpf2 g2) {
        return new GameTypeAuto.Vendor() {
            @Override public int type() {
                GameState now = read33(g2);
                return now == null ? GameTypeAuto.UNKNOWN : now.auto ? GameTypeAuto.AUTO : GameTypeAuto.MANUAL;
            }
            @Override public boolean refused() { return false; }
            @Override public boolean auto() throws Exception { return g2.setGameModeType(GameModeType.AUTO); }   // IGmpf2 34(1)
        };
    }

    /** IGmpf2 33, or null when unreadable. p6-hal. */
    private static GameState read33(Play6Gmpf2 g2) {
        try {
            return GameState.of(g2.getGameModeProp());                               // IGmpf2 33
        } catch (Throwable t) {
            Log.w(TAG, "33: " + t);
            return null;
        }
    }
}
