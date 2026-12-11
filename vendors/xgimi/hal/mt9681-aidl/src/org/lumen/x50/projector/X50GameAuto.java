// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.game.AllmGame;
import org.lumen.projector.panel.X50GameIo;

/**
 * The MT9681 driver of core {@link AllmGame}: the stock player's game mode start from the ALLM events (TV 19 / 20) and
 * the game picture re-send (stock afterGameModeApi) after a start, a vendor game mode event (16), a stable signal and an
 * HDR type change, then the user's picture mode of the game mode when the option allows it (core GamePicture,
 * X50GamePicture), then the user's HDR pick of the game mode (core GameHdr, GameSequences.hdrKeep) after the vendor's
 * own forced tone mapping, then the user's original frame in game mode when the option Allow original frame rate in game
 * mode keeps it (org.lumen.aipq.GameOriginalFrame, X50GameFrame), which also looks before a start of its own.
 * Events from the X50AiPq event sink (binder thread); every call on the lumen-hal thread: TV 4, DM 77,
 * DM 148, TV 130, TV 131, then for a start DM 76(the option read) and DM 146(0); the re-send through the game menu's
 * gates (GameSequences.reassert: the VRR and game picture getters and setters, read back). The close branches stay in
 * {@link X50NonGameClose}. Only on a model whose stock menu has the game mode row.
 */
final class X50GameAuto {
    private static final String TAG = "LumenGame";
    /** lumen-hal: the newest re-send request (an older pending one is dropped) and the end of the echo window. */
    private static int sAsk;
    private static long sEchoUntil;

    private X50GameAuto() {}

    /** The GmTvManager event sink (binder thread). */
    static void onTvEvent(final int type, final String msg) {
        if (AllmGame.starts(type, msg)) HalThread.post("allm game", g -> start(g, type, msg));
        if (AllmGame.reasserts(type, msg)) HalThread.post("game picture", g -> ask(g, "event " + type + " " + msg));
    }

    /** lumen-hal: one start check of the port TV 4 reads. */
    private static void start(Gmpf g, int type, String msg) {
        if (!X50NonGameClose.offered()) return;
        int src;
        try {
            src = g.currentInputSource();                                                     // TV 4
        } catch (Throwable t) {
            Log.w(TAG, "ALLM start check: TV 4: " + t);
            return;
        }
        if (src < GameHal.SOURCE_MIN || src > GameHal.SOURCE_MAX) return;                     // no port on screen
        try {
            String r = AllmGame.check(vendor(g), type, msg, src, X50NonGameClose.gameDevice(src));
            Log.i(TAG, "HDMI " + src + " ALLM start check (" + type + " " + msg + "): " + r);
            if (r.startsWith("on")) ask(g, "game mode start");
        } catch (Throwable t) {
            Log.w(TAG, "HDMI " + src + " ALLM start check: " + t);
        }
    }

    /** lumen-hal: one re-send {@link AllmGame#AFTER_MS} later; a newer request replaces a pending one, an echo is dropped. */
    private static void ask(Gmpf g, final String why) {
        if (!X50NonGameClose.offered()) return;
        if (SystemClock.uptimeMillis() < sEchoUntil) return;                              // our own writes' events
        final int ask = ++sAsk;
        HalThread.postDelayed("game picture", g2 -> {
            if (ask != sAsk) return;
            int src = g2.currentInputSource();                                                // TV 4
            if (src < GameHal.SOURCE_MIN || src > GameHal.SOURCE_MAX) return;
            String r = X50GameIo.gates().reassert(g2, src);
            String pic = pictureKeep(g2);                                                   // core GamePicture
            String frame = X50GameFrame.look(g2, g2, g2, X50GameFrame.rows(App.bootModel()));   // GameOriginalFrame
            String hdr = X50GameIo.gates().hdrKeep(g2, src);                                // core GameHdr
            sEchoUntil = SystemClock.uptimeMillis() + AllmGame.ECHO_MS;
            Log.i(TAG, "HDMI " + src + " game picture (" + why + "): " + r + "; picture mode: " + pic
                    + "; original frame: " + frame + "; HDR pick: " + hdr);
        }, AllmGame.AFTER_MS);
    }

    /** lumen-hal: the user's picture mode of the game mode (core GamePicture), nothing read without a pick or a hold. */
    private static String pictureKeep(Gmpf g) {
        try {
            String model = App.bootModel();
            return X50GamePicture.keep(X50GamePicture.vendor(g, g, g, g, ModelMenu.of(model), SystemClock::sleep,
                    X50Features.featuresOf(model)));
        } catch (Throwable t) {
            return "nothing sent: " + t;
        }
    }

    /** The MT9681 calls of the shared start check. */
    private static AllmGame.Vendor vendor(final Gmpf g) {
        return new AllmGame.Vendor() {
            @Override public int option() throws Exception { return g.gameOption(); }          // DM 77
            @Override public int[] prop() throws Exception { return g.gameProp(); }            // DM 148
            @Override public boolean allmSwitch() throws Exception { return g.allm(); }        // TV 130
            @Override public boolean allm(int port) throws Exception { return g.allmStatus(port); }  // TV 131
            @Override public boolean on(int option) throws Exception {
                X50GameFrame.look(g, g, g, X50GameFrame.rows(App.bootModel()));              // the user's value first
                // gmuiapi DisplayManager.setGameModeOption: 76, then setGameModeState(0) (game mode separated version)
                return g.gameOptionSet(option) & g.gameStateSet(true);                         // DM 76, DM 146(0)
            }
        };
    }
}
