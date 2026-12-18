// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.core.StereoCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.netapi.Projector;
import org.lumen.signal.HdmiRxBridge;
import org.lumen.signal.HdmiRxInfo;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalReader;

/**
 * Core's capability "stereo" (Core API 6, StereoCap) on the projector app: a family's own 3D path when it handed one
 * over ({@link #family}: a stock that hides 3D while the hardware shows it), else the menu's stock 3D row
 * ({@link #FEATURE}: its options, its stock refusals and read-back through the menu engine, the same path as the user's
 * row; no vendor call of its own). The HDMI receiver's 3D facts come from the image's receiver bridge (lumen-signal
 * HdmiRxBridge) on the models whose signal rows have it (the hdmi_format item). Menu changes of the 3D row reach the
 * capability off the main thread (a module's write waits for the main thread while it holds the capability).
 */
final class StereoCaps {
    static final String TAG = "LumenStereo";
    /** The menu's 3D row (lumen-menu FeatureId.PICTURE_3D). */
    static final String FEATURE = "picture.3d";
    /** The menu's read is a full read of the unit: at most every 5 s (between reads Core answers what it saw). */
    static final long MENU_READ_MS = 5_000;
    /** The receiver bridge: one reading a second at most, on a timer (its read costs the receiver milliseconds). */
    static final long RECEIVER_MS = 1_000;

    private static volatile StereoCap.Unit sFamily;
    private static volatile StereoCap sCap;
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lumen-stereo");
        t.setDaemon(true);
        return t;
    });

    private StereoCaps() {}

    /** A family's own 3D path (LumenCore.stereo), before install. */
    static void family(StereoCap.Unit unit) {
        sFamily = unit;
    }

    /** LumenCore.start: the capability over the family's path or the menu's 3D row. */
    static synchronized void install() {
        if (sCap != null) return;
        StereoCap.Unit unit = sFamily != null ? sFamily : new MenuStereo();
        StereoCap cap = new StereoCap(unit, new BridgeReceiver(sFamily != null), CoreHolder.EVENTS, SystemClock::uptimeMillis,
                ONE);                              // a gone holder's mode goes off here, never on Core's gone (HAL) thread
        sCap = cap;
        LumenCore.capability(CoreProtocol.CAP_STEREO, cap);
        Log.i(TAG, "stereo: " + (sFamily != null ? "the family's own 3D path" : "the menu's 3D row"));
    }

    /** The user wrote the menu's 3D row (FeatureWatch, any thread). */
    static void menuChanged(String value) {
        StereoCap c = sCap;
        if (c != null && value != null) ONE.execute(() -> c.changed(value));
    }

    /** The menu's stock 3D row: Projector features / read / set of {@link #FEATURE}. */
    static final class MenuStereo implements StereoCap.Unit {
        private volatile List<String> modes;

        /**
         * The menu engine on the menu's thread (CoreHolder.engine, MenuThread): getting it builds the menu on its first
         * use, and Core's capabilities are asked on binder threads (a module's first OP_CAPS lists the limits of this
         * one). A menu that did not build is no engine now: the 3D row is not there yet, the next ask tries again.
         */
        private static Projector engine() {
            try {
                return CoreHolder.engine();
            } catch (RuntimeException e) {
                Log.w(TAG, "menu engine: " + e);
                return null;
            }
        }

        @Override public List<String> modes() {
            List<String> m = modes;
            if (m != null) return m;
            Projector p = engine();
            if (p == null) return Collections.emptyList();
            List<String> found = new ArrayList<>();
            try {
                for (Projector.Feature f : p.features()) {
                    if (!FEATURE.equals(f.id)) continue;
                    for (String o : f.options) if (!StereoCap.OFF.equals(o)) found.add(o);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "features: " + e);
                return Collections.emptyList();
            }
            m = Collections.unmodifiableList(found);
            modes = m;
            return m;
        }

        @Override public String read() {
            Projector p = engine();
            return p == null ? null : p.read().get(FEATURE);
        }

        @Override public String write(String mode) {
            Projector p = engine();
            if (p == null) return CoreProtocol.STEREO_VENDOR;
            Projector.Outcome o = p.set(FEATURE, mode);
            if (o.kind == Projector.Outcome.Kind.DONE) return null;
            return o.kind == Projector.Outcome.Kind.REFUSED && o.reason != null ? o.reason : CoreProtocol.STEREO_VENDOR;
        }

        @Override public long readMs() { return MENU_READ_MS; }
    }

    /** The image's HDMI receiver bridge, where the model's signal rows have it. */
    static final class BridgeReceiver implements StereoCap.Receiver {
        private final boolean costly;

        /** {@code costly}: a family's own 3D path (its receiver stalls the picture on a read): no timer reads. */
        BridgeReceiver(boolean costly) {
            this.costly = costly;
        }

        static boolean present() {
            SignalReader r = SignalPanel.reader();
            return r != null && r.items().contains(SignalItem.HDMI_FORMAT);
        }

        @Override public StereoCap.Reading read() throws Exception {
            if (!present()) return null;
            HdmiRxInfo i = HdmiRxBridge.readNow();
            if (i == null || i.port < 0 || i.width <= 0 || i.height <= 0) return null;
            return new StereoCap.Reading(i.port, i.width, i.height, i.interlaced, i.structure);
        }

        @Override public long minMs() { return costly ? 2 * RECEIVER_MS : RECEIVER_MS; }

        @Override public boolean periodic() { return !costly; }
    }
}
