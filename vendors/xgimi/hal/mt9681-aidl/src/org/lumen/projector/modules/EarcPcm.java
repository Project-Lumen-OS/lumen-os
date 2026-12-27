// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.util.Map;

import org.lumen.core.HdmiAudioCap;
import org.lumen.core.android.LumenCore;
import org.lumen.hdmi.EdidBridge;
import org.lumen.hdmi.HdmiRelink;
import org.lumen.hdmi.InputWindow;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.cec.EarcLink;

/**
 * Lumen Core's hdmi_audio and hdmi_dv on a family whose image ships the EDID bridge (lumen_edid.rc / lumen_edid.sh of
 * the vendor layer): the capabilities (lumen-core HdmiAudioCap, the one owner of the EDID copy set with its PCM and
 * Dolby Vision layers, the rules and the safety) over this projector's eARC link (EarcLink), the bridge (EdidBridge)
 * and the relink (HdmiRelink: the input on screen reads its EDID again). {@link Watch} tells the capability when eARC goes (the PCM
 * copies go at once) and which input is on screen once it stayed there {@value #SETTLE_MS} ms (a due reload). At install, binds an
 * earlier run of the app left are taken away, then the stock files are read once (which inputs carry Dolby Vision). What the bridge does not
 * do is asked again on its thread (lumen-core Debt).
 */
public final class EarcPcm {
    public static final String TAG = "LumenEarcPcm";
    static final long SETTLE_MS = 4_000L;
    private static HdmiAudioCap sCap;

    private EarcPcm() {}

    /** The EDID copy set's owner once installed (dv_black's EDID floor, DvBlackFamily), null before. */
    public static synchronized HdmiAudioCap cap() {
        return sCap;
    }

    /** App.onCreate: {@code route} = the family's sound path for received PCM (Core's limits "route"). */
    public static synchronized void install(String route) {
        if (sCap != null) return;
        // the bridge's thread: the leftover unbind, the watch and the release of a gone module's copies (Core reports a
        // gone module on its HAL thread, which must never wait for the bridge's seconds)
        HandlerThread t = new HandlerThread("lumen-earc-pcm");
        t.start();
        final Handler h = new Handler(t.getLooper());
        final HdmiAudioCap cap = new HdmiAudioCap(new HdmiAudioCap.Unit() {
            @Override public boolean earcLinked() { return EarcLink.linked(); }

            @Override public Map<String, byte[]> stock() throws Exception { return EdidBridge.stock(); }

            @Override public boolean bind(Map<String, byte[]> files) throws Exception { return EdidBridge.bind(files); }

            @Override public boolean unbind() { return EdidBridge.release(); }

            @Override public Boolean unbindLeft() { return EdidBridge.unbind(); }

            @Override public int shownPort() { return InputWindow.get().session(); }

            @Override public boolean reload(int port, String why) { return HdmiRelink.reloadShown(port, why); }

            @Override public String route() { return route; }
        }, h::postDelayed);
        sCap = cap;
        LumenCore.capability(CoreProtocol.CAP_HDMI_AUDIO, cap);
        // Dolby Vision off per input (Core API 10): the second layer of the same copy set, no verb where no input's
        // stock files carry the Dolby block (the read below tells it)
        LumenCore.capability(CoreProtocol.CAP_HDMI_DV, cap.dolby());
        h.post(() -> {
            try {
                cap.startup();
            } catch (Throwable x) {
                Log.w(TAG, "leftover binds: " + x);
            }
        });
        Watch w = new Watch(h, cap);
        EarcLink.listen(w::onEarc);
        InputWindow.get().addListener(w);
        Log.i(TAG, "hdmi_audio ready, route " + route);
    }

    /** What the capability hears, on the bridge's thread: the link of eARC at once, the input on screen when it has stayed there. */
    static final class Watch implements InputWindow.Listener {
        private final Handler h;
        private final HdmiAudioCap cap;
        private int port, told;
        private final Runnable settled = this::settled;

        Watch(Handler h, HdmiAudioCap cap) {
            this.h = h;
            this.cap = cap;
        }

        void onEarc(boolean linked) { h.post(() -> tell(() -> cap.onEarc(linked))); }

        @Override public void onPort(int p) { h.post(() -> shown(p)); }

        private void shown(int p) {
            if (p == port) return;                              // told after every decision, also of the same input
            port = p;
            h.removeCallbacks(settled);
            h.postDelayed(settled, SETTLE_MS);
        }

        private void settled() {
            if (port == told) return;
            told = port;
            tell(() -> cap.onPort(port));
        }

        /** A bridge that does not answer must not end the process of the menu. */
        private static void tell(Runnable r) {
            try {
                r.run();
            } catch (Throwable x) {
                Log.w(TAG, "watch: " + x);
            }
        }
    }
}
