// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.hdmi.EdidModes;
import org.lumen.hdmi.RelinkHost;

import java.util.function.Consumer;

/**
 * The X50 family's side of the shared HDMI relink (apps/core/lumen-hdmi HdmiRelink): GmTvManager 106 getSignalStatus
 * and 39 / 40 get / setEdidVersion with the two stock HDMI mode values (HdmiHal.EDID: Compatible 0, Enhanced 1), on
 * the "lumen-hal" thread. The vendor binder is fetched per call (lumen-hal AidlTransport), so there is no connect event:
 * a flip left over by a crash is written back once at the process start. No lamp-only standby on this family (its
 * power key sleeps the projector, PowerManager says so). tvinput's ports from its provider (HdmiSource.readPorts).
 * Data and plumbing only.
 */
final class X50RelinkHost implements RelinkHost {
    private static final String TAG = "LumenRelink";
    /** The EDID versions TV 40 takes on this family (Gmpf.edidVersionSet refuses any other). */
    static final int[] EDID_VERSIONS = HdmiHal.EDID.wires();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Vendor vendor(Gmpf g) {
        return new Vendor() {
            @Override public int signalStatus() throws Exception { return g.signalStatus(); }
            @Override public int edidVersion() throws Exception { return g.edidVersion(); }
            @Override public boolean setEdidVersion(int v) throws Exception { return g.edidVersionSet(v); }
            @Override public int[] edidVersions() { return EDID_VERSIONS.clone(); }
        };
    }

    /**
     * The input source read of the stock HDMI audio keys (lumen-hdmi HdmiAudio): TV 4 getCurrentInputSource with a
     * client of its own, on the keys' thread, never queued on "lumen-hal".
     */
    static org.lumen.hdmi.HdmiAudioKeys.Source audioSource() {
        return new Gmpf()::currentInputSource;
    }

    @Override public String tag() { return TAG; }

    @Override public int edidFirst() { return HdmiHal.EDID.wire(EdidModes.COMPATIBLE); }

    @Override public int edidSecond() { return HdmiHal.EDID.wire(EdidModes.ENHANCED); }

    @Override public <T> void query(Read<T> r, Consumer<T> onMain) {
        HalThread.post("relink read", g -> {
            T v = null;
            try {
                v = r.run(vendor(g));
            } catch (Throwable t) {
                Log.w(TAG, "read: " + t);
            }
            final T out = v;
            MAIN.post(() -> onMain.accept(out));
        });
    }

    @Override public boolean run(Job j) {
        HalThread.post("relink", g -> j.run(vendor(g)));
        return true;
    }

    @Override public boolean runDelayed(Job j, long ms, Runnable ifSkipped) {
        HalThread.postDelayed("relink later", g -> j.run(vendor(g)), ms);
        return true;
    }

    @Override public void onConnect(Job j) { run(j); }

    @Override public boolean standby() { return false; }

    @Override public int[] shownPorts(Context ctx) { return HdmiSource.readPorts(ctx); }

    @Override
    public boolean inactiveSourceSleep() {
        return org.lumen.projector.Family.INACTIVE_SOURCE_SLEEP;
    }
}
