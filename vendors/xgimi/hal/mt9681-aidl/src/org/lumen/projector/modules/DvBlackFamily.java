// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;

import org.lumen.core.DvBlackCap;
import org.lumen.core.HdmiAudioCap;
import org.lumen.core.android.LumenCore;
import org.lumen.hdmi.EdidBridge;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's dv_black (Core API 11, lumen-core DvBlackCap: the black floor of the Dolby Vision display target) on
 * the MT9681 family: the image's EDID bridge with its dv verbs (lumen_edid.sh: one RAM layer over the vendor's DV user
 * files, never taken away before a restart), the vendor's rebuild (its own DV screen size call with the current size
 * and gain, {@link Vendor#rebuild}), and hdmi_audio's EDID copy set for the inputs' Target Min PQ (EarcPcm). Only on
 * models whose menu has the DV screen page and an image whose bridge answers dvstate. A DV screen size or gain change
 * from the menu ({@link Vendor#onScreen}) re-applies what the layer holds with the new size.
 */
public final class DvBlackFamily {
    public static final String TAG = "LumenDvBlack";
    /** In the app's own files: a DV screen size the vendor wrote only into the layer (DvBlackCap.Unit#stale). */
    static final String STALE = "dv_black_stale";
    /** A bridge that does not answer yet is asked again: an image without the dv verbs says no each time, a slow start does not. */
    private static final int TRIES = 4;
    private static final long AGAIN_MS = 30_000L;
    private static DvBlackCap sCap;

    /** What the family's HAL side gives (Mt9681Modules wires it). */
    public interface Vendor {
        /** The model's menu has the DV screen page (the vendor's DV target with a screen size). */
        boolean screenPage();

        /** The vendor's own DV screen size call with the current size and gain; false when it refused. */
        boolean rebuild() throws Exception;

        /** {@code r} runs after every DV screen size or gain the menu sends. */
        void onScreen(Runnable r);
    }

    private DvBlackFamily() {}

    /** Process start, after EarcPcm.install: the capability on its own thread once the bridge answered. */
    public static synchronized void install(Context ctx, Vendor v) {
        if (sCap != null || !EdidBridge.present() || !v.screenPage()) return;
        HandlerThread t = new HandlerThread("lumen-dv-black");
        t.start();
        final Handler h = new Handler(t.getLooper());
        final File stale = new File(ctx.getFilesDir(), STALE);
        final DvBlackCap cap = new DvBlackCap(new DvBlackCap.Unit() {
            @Override public Map<String, byte[]> stock() throws Exception { return EdidBridge.dvStock(); }

            @Override public int open() { return EdidBridge.dvOpen(); }

            @Override public boolean rebuild() throws Exception { return v.rebuild(); }

            @Override public Map<String, byte[]> top() throws Exception { return EdidBridge.dvTop(); }

            @Override public boolean seal(Map<String, byte[]> files) throws Exception { return EdidBridge.dvSeal(files); }

            @Override public int layered() {
                String s = EdidBridge.dvState();
                if (s == null) return -1;
                try {
                    return Integer.parseInt(s.split(" ")[0]);
                } catch (NumberFormatException e) {
                    return -1;
                }
            }

            @Override public String floor(int code) {
                HdmiAudioCap edid = EarcPcm.cap();
                return edid == null ? "no EDID copy set" : edid.floor(code);
            }

            @Override public boolean stale() { return stale.isFile(); }

            @Override public void stale(boolean on) {
                try {
                    if (on) new FileOutputStream(stale).close();
                    else if (!stale.delete() && stale.exists()) Log.w(TAG, "stale flag stays");
                } catch (IOException e) {
                    Log.w(TAG, "stale flag: " + e);
                }
            }
        }, h::postDelayed);
        sCap = cap;
        h.post(() -> begin(h, cap, v, TRIES));
    }

    /** The bridge's thread. A corrected floor that an earlier run has left goes only through the capability, so one missed answer is not the end. */
    private static void begin(Handler h, DvBlackCap cap, Vendor v, int tries) {
        try {
            if (EdidBridge.dvState() == null) {
                Log.i(TAG, "the image's EDID bridge has no dv verbs, or does not answer: no dv_black");
                if (tries > 1) h.postDelayed(() -> begin(h, cap, v, tries - 1), AGAIN_MS);
                return;
            }
            cap.startup();
            LumenCore.capability(CoreProtocol.CAP_DV_BLACK, cap);
            v.onScreen(cap::onScreen);
            Log.i(TAG, "dv_black ready: " + cap.last());
        } catch (Throwable x) {
            Log.w(TAG, "install: " + x);
        }
    }
}
