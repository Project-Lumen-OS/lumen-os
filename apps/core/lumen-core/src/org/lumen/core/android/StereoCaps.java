// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.lumen.core.StereoCap;
import org.lumen.core.StereoReceiver;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;
import org.lumen.signal.SignalState;

/**
 * Core's capability "stereo" (Core API 6, StereoCap) on the projector app: a family's own 3D path when it handed one
 * over ({@link #family}: a stock that hides 3D while the hardware shows it), else the menu's stock 3D row
 * ({@link #FEATURE}: its options, its stock refusals and read-back through the menu engine, the same path as the user's
 * row; no vendor call of its own). The HDMI receiver's 3D facts are the projector's one signal state's (StereoReceiver).
 * Menu changes of the 3D row reach the capability off the main thread (a module's write waits for the main thread while
 * it holds the capability).
 */
final class StereoCaps {
    static final String TAG = "LumenStereo";
    /** The menu's 3D row (lumen-menu FeatureId.PICTURE_3D). */
    static final String FEATURE = "picture.3d";
    /** The menu's read is a full read of the unit: at most every 5 s (between reads Core answers what it saw). */
    static final long MENU_READ_MS = 5_000;

    /** The modes that modules have on the screen, until the next boot. */
    private static final String HELD = "sys.lumen.stereo";

    private static volatile StereoCap.Unit sFamily;
    private static volatile StereoCap sCap;
    private static final ScheduledExecutorService ONE = Executors.newSingleThreadScheduledExecutor(r -> {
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
        StereoCap cap = new StereoCap(unit, new StereoReceiver(SignalState::running), CoreHolder.EVENTS, SystemClock::uptimeMillis,
                // a gone holder's mode goes off here, never on Core's gone (HAL) thread
                (job, afterMs) -> ONE.schedule(job, afterMs, TimeUnit.MILLISECONDS),
                new StereoCap.Mark() {
                    @Override public String get() { return SystemProperties.get(HELD, ""); }

                    @Override public void set(String mode) { SystemProperties.set(HELD, mode); }
                });
        sCap = cap;
        LumenCore.capability(CoreProtocol.CAP_STEREO, cap);
        ONE.execute(cap::left);                    // asked again until the vendor and the menu have started
        Log.i(TAG, "stereo: " + (sFamily != null ? "the family's own 3D path" : "the menu's 3D row"));
    }

    /** The menu's 3D row was written (FeatureWatch, any thread), by the user unless it is Core's own write that comes back. */
    static void menuChanged(String value) {
        StereoCap c = sCap;
        if (c != null && value != null && !c.own(value)) ONE.execute(() -> c.changed(value));
    }

    /** The menu's stock 3D row: Projector features / read / set of {@link #FEATURE}. */
    static final class MenuStereo implements StereoCap.Unit {
        /** The menu engine (CoreHolder.engine, on the menu's thread); none yet: the next ask tries again. */
        private static Projector engine() {
            try {
                return CoreHolder.engine();
            } catch (RuntimeException e) {
                Log.w(TAG, "menu engine: " + e);
                return null;
            }
        }

        @Override public List<String> modes() {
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
            return Collections.unmodifiableList(found);
        }

        @Override public String read() {
            Projector p = engine();
            return p == null ? null : p.read().get(FEATURE);
        }

        @Override public String write(String mode) {
            Projector p = engine();
            if (p == null) return CoreProtocol.STEREO_VENDOR;
            Projector.Outcome o = p.set(FEATURE, mode);
            // taken, unless the read behind it says that the projector shows something else
            if (o.kind == Projector.Outcome.Kind.DONE) return o.now == null || o.now.equals(mode) ? null : CoreProtocol.STEREO_VENDOR;
            return o.kind == Projector.Outcome.Kind.REFUSED && o.reason != null ? o.reason : CoreProtocol.STEREO_VENDOR;
        }

        @Override public long readMs() { return MENU_READ_MS; }
    }
}
