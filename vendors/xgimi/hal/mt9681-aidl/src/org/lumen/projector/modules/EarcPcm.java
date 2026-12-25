// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.util.Map;

import org.lumen.core.HdmiAudioCap;
import org.lumen.hdmi.EdidBridge;
import org.lumen.hdmi.HdmiRelink;
import org.lumen.hdmi.InputWindow;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.cec.EarcLink;

/**
 * Lumen Core's hdmi_audio and hdmi_dv on a family whose image ships the EDID bridge (lumen_edid.rc / lumen_edid.sh of
 * the vendor layer): the capabilities (lumen-core HdmiAudioCap, the one owner of the EDID copy set with its PCM and
 * Dolby Vision layers, the rules and the safety) over this projector's eARC link (EarcLink), the bridge (EdidBridge)
 * and the relink (HdmiRelink: the input on screen reads its EDID again). A watcher every
 * {@value #WATCH_MS} ms tells the capability when eARC goes (the PCM copies go at once) and which input is on screen
 * once it stayed there {@value #SETTLE_MS} ms (a due reload). At install, binds an earlier run of the app left are taken
 * away, then the stock files are read once (which inputs carry Dolby Vision).
 * Today: the MT9681 families (X50 Ultra, Ultra Max, TITAN, RS30, MIRA, AURA: X50 App).
 */
public final class EarcPcm {
    public static final String TAG = "LumenEarcPcm";
    static final long WATCH_MS = 2_000L, SETTLE_MS = 4_000L;
    private static HdmiAudioCap sCap;

    private EarcPcm() {}

    /** The EDID copy set's owner once installed (dv_black's EDID floor, DvBlackFamily), null before. */
    public static synchronized HdmiAudioCap cap() {
        return sCap;
    }

    /** App.onCreate: {@code route} = the family's sound path for received PCM (Core's limits "route"). */
    public static synchronized void install(String route) {
        if (sCap != null) return;
        // the bridge's thread: the leftover unbind, the watcher and the release of a gone module's copies (Core reports a
        // gone module on its HAL thread, which must never wait for the bridge's seconds)
        HandlerThread t = new HandlerThread("lumen-earc-pcm");
        t.start();
        final Handler h = new Handler(t.getLooper());
        final HdmiAudioCap cap = new HdmiAudioCap(new HdmiAudioCap.Unit() {
            @Override public boolean earcLinked() { return EarcLink.linked(); }

            @Override public Map<String, byte[]> stock() throws Exception { return EdidBridge.stock(); }

            @Override public boolean bind(Map<String, byte[]> files) throws Exception { return EdidBridge.bind(files); }

            @Override public boolean unbind() throws Exception {
                EdidBridge.unbind();
                return true;
            }

            @Override public int shownPort() { return InputWindow.get().session(); }

            @Override public boolean reload(int port, String why) { return HdmiRelink.reloadShown(port, why); }

            @Override public String route() { return route; }
        }, h::post);
        sCap = cap;
        org.lumen.core.android.LumenCore.capability(CoreProtocol.CAP_HDMI_AUDIO, cap);
        // Dolby Vision off per input (Core API 10): the second layer of the same copy set, no verb where no input's
        // stock files carry the Dolby block (the read below tells it)
        org.lumen.core.android.LumenCore.capability(CoreProtocol.CAP_HDMI_DV, cap.dolby());
        h.post(() -> {
            try {
                if (EdidBridge.unbind()) cap.leftover(1, 2, 3, 4);
                cap.learn();
            } catch (Throwable x) {
                Log.w(TAG, "leftover binds: " + x);
            }
        });
        h.postDelayed(new Runnable() {
            boolean linked;
            int port, told;
            long since;

            @Override public void run() {
                try {
                    boolean l = EarcLink.linked();
                    if (l != linked) {
                        linked = l;
                        cap.onEarc(l);
                    }
                    int p = InputWindow.get().session();
                    long now = SystemClock.uptimeMillis();
                    if (p != port) {
                        port = p;
                        since = now;
                    } else if (p != told && now - since >= SETTLE_MS) {
                        told = p;
                        cap.onPort(p);
                    }
                } catch (Throwable x) {
                    Log.w(TAG, "watch: " + x);
                }
                h.postDelayed(this, WATCH_MS);
            }
        }, WATCH_MS);
        Log.i(TAG, "hdmi_audio ready, route " + route);
    }
}
