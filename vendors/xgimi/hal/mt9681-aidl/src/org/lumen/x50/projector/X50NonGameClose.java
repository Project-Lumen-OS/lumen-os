// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.util.Log;

import org.lumen.hdmiports.GameDevices;
import org.lumen.menu.FeatureId;
import org.lumen.projector.game.NonGameClose;

import java.util.List;

/**
 * The MT9681 driver of the stock HDMI player's game mode close for a source that is not a game (core
 * {@link NonGameClose}, the rule GameProfile runs on the gmpf families). The stock X50 / TITAN 1.3.38 player checks
 * once the source's CEC name is known (GameMode.check) and on three GmTvManager events of its setGmTvListener: game mode
 * changed (dealGameModeChange), the source left ALLM ("status:0") and the ALLM switch changed. Here: once
 * {@link NonGameClose#AFTER_MS} after HdmiSource put a port on the video window ({@link #onSwitch}), and on the same three
 * events ({@link #onTvEvent}, the X50AiPq event sink) while TV 4 reads a port. Calls on the lumen-hal thread: DM 77,
 * DM 148, TV 130, TV 131 (switch on only), DM 146(1). The game device is a console behind the port in the framework's
 * CEC list (lumen-hdmiports GameDevice, as GameProfile). Only on a model whose stock menu has the game mode row.
 */
final class X50NonGameClose {
    private static final String TAG = "LumenGame";
    /** The stock player's GmTvManager events (xhplayer utils/TV GMTV_STATUS_GAME, TV_ALLM_STATUS, TV_ALLM_SW_STATUS_CHANGE). */
    static final int EV_GAME = 16, EV_ALLM = 19, EV_ALLM_SWITCH = 20;
    /** The source left ALLM (TV_ALLM_STATUS message). */
    static final String ALLM_OFF = "status:0";

    private static volatile Context sApp;
    /** lumen-hal: the session of the pending start check (a newer switch drops it). */
    private static int sSession;
    private static Boolean sOffered;

    private X50NonGameClose() {}

    /** App.onCreate (through X50AiPq.install), main thread. */
    static void install(Context ctx) {
        sApp = ctx.getApplicationContext();
    }

    /** Why a vendor event runs the check, null when it does not (any thread). */
    static String reason(int type, String msg) {
        if (type == EV_GAME) return "game mode changed " + msg;
        if (type == EV_ALLM && msg != null && msg.contains(ALLM_OFF)) return "the source left ALLM";
        if (type == EV_ALLM_SWITCH) return "ALLM switch " + msg;
        return null;
    }

    /** The GmTvManager event sink (binder thread). */
    static void onTvEvent(int type, String msg) {
        final String why = reason(type, msg);
        if (why != null) HalThread.post("non game close", g -> check(g, why));
    }

    /** lumen-hal, HdmiSource right after its TV 3: a port on the video window gets its check after the windows. */
    static void onSwitch(int source) {
        final int session = ++sSession;
        if (source < GameHal.SOURCE_MIN || source > GameHal.SOURCE_MAX) return;
        HalThread.postDelayed("non game close", g -> {
            if (session == sSession) check(g, "session start");
        }, NonGameClose.AFTER_MS);
    }

    /** lumen-hal: one check of the port TV 4 reads. */
    private static void check(Gmpf g, String why) {
        if (!offered()) return;
        int src;
        try {
            src = g.currentInputSource();                                                     // TV 4
        } catch (Throwable t) {
            Log.w(TAG, "non game check (" + why + "): TV 4: " + t);
            return;
        }
        if (src < GameHal.SOURCE_MIN || src > GameHal.SOURCE_MAX) return;                     // no port on screen
        try {
            Log.i(TAG, "HDMI " + src + " non game check (" + why + "): "
                    + NonGameClose.check(vendor(g), src, gameDevice(src)));
        } catch (Throwable t) {
            Log.w(TAG, "HDMI " + src + " non game check (" + why + "): " + t);
        }
    }

    /** The MT9681 calls of the shared check. */
    private static NonGameClose.Vendor vendor(final Gmpf g) {
        return new NonGameClose.Vendor() {
            @Override public int option() throws Exception { return g.gameOption(); }          // DM 77
            @Override public int[] prop() throws Exception { return g.gameProp(); }            // DM 148
            @Override public boolean allmSwitch() throws Exception { return g.allm(); }        // TV 130
            @Override public boolean allm(int port) throws Exception { return g.allmStatus(port); }  // TV 131
            @Override public boolean close() throws Exception { return g.gameStateSet(false); }      // DM 146(1)
        };
    }

    /** A console behind the port in the framework's CEC list; null when the list cannot be read. */
    static Boolean gameDevice(int port) {
        Context c = sApp;
        if (c == null) return null;
        try {
            HdmiControlManager m = c.getSystemService(HdmiControlManager.class);
            List<HdmiDeviceInfo> l = m == null ? null : m.getConnectedDevices();
            return l == null ? null : GameDevices.find(l, port) != null;
        } catch (Throwable t) {
            Log.w(TAG, "CEC device list: " + t);
            return null;
        }
    }

    /** The model's stock menu has the game mode row (Mt9681Features, the family table). */
    static boolean offered() {
        if (sOffered == null) sOffered = Mt9681Features.featuresOf(App.bootModel()).contains(FeatureId.GAME_MODE);
        return sOffered;
    }
}
