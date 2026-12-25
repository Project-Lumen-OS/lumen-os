// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.lumen.core.CoreCalls;
import org.lumen.core.SignalInfo;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorPanel;
import org.lumen.sensors.SensorReader;
import org.lumen.sensors.SensorValues;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalState;

/**
 * Core's capabilities "signal" and "sensors" on every model. "signal" is the projector's one signal state (lumen-signal
 * SignalState) in the words of the Core API ({@link SignalInfo}): what the signal panel shows, read once for everybody.
 * "sensors" is the reader the family gave its sensor card (lumen-sensors SensorReader), one read at most every
 * {@link #MIN_MS} (a faster ask gets the last values): reads cost the vendor service time.
 */
final class ReadingCaps {
    static final long MIN_MS = 1000;
    private static final long WAIT_MS = 1500;

    private ReadingCaps() {}

    /** Both capabilities; each finds its state or reader when asked (the panels install theirs at app start). */
    static void install() {
        LumenCore.capability(CoreProtocol.CAP_SIGNAL, new SignalCap());
        LumenCore.capability(CoreProtocol.CAP_SENSORS, new Sensors());
    }

    static final class SignalCap implements CoreCalls.Capability {
        @Override public String[] verbs() { return SignalState.running() == null ? new String[0] : new String[] {"info"}; }

        @Override public Map<String, String> limits() {
            Map<String, String> m = new LinkedHashMap<>();
            SignalState s = SignalState.running();
            if (s == null) return m;
            m.put("min_ms", String.valueOf(MIN_MS));
            List<String> items = new ArrayList<>();
            for (SignalItem i : s.items()) if (i.hal || i.bridge) items.add(i.token);
            m.put("items", String.join(",", items));
            return m;
        }

        @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
            SignalState s = SignalState.running();
            if (!"info".equals(verb) || s == null) return null;
            return SignalInfo.of(s, this, WAIT_MS);
        }
    }

    static final class Sensors implements CoreCalls.Capability {
        private static <T> T await(java.util.function.Consumer<java.util.function.Consumer<T>> read) throws InterruptedException {
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<T> out = new AtomicReference<>();
            new Handler(Looper.getMainLooper()).post(() -> read.accept(v -> {
                out.set(v);
                done.countDown();
            }));
            done.await(WAIT_MS, TimeUnit.MILLISECONDS);
            return out.get();
        }

        private Map<String, Object> last;
        private long at = -1;

        @Override public String[] verbs() { return SensorPanel.reader() == null ? new String[0] : new String[] {"read"}; }

        @Override public Map<String, String> limits() {
            Map<String, String> m = new LinkedHashMap<>();
            SensorReader r = SensorPanel.reader();
            if (r == null) return m;
            m.put("min_ms", String.valueOf(MIN_MS));
            List<String> items = new ArrayList<>();
            for (SensorItem i : r.items()) items.add(i.name().toLowerCase(java.util.Locale.ROOT));
            m.put("items", String.join(",", items));
            return m;
        }

        @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client)
                throws Exception {
            SensorReader r = SensorPanel.reader();
            if (!"read".equals(verb) || r == null) return null;
            long now = android.os.SystemClock.uptimeMillis();
            if (last != null && at >= 0 && now - at < MIN_MS) return last;
            List<SensorItem> items = new ArrayList<>();
            for (SensorItem i : r.items()) if (i.hal) items.add(i);
            SensorValues v = await(cb -> r.read(items, cb::accept));
            Map<String, Object> m = new LinkedHashMap<>();
            if (v != null) {
                if (v.tempSystem != null) m.put("temp_system", v.tempSystem);
                if (v.tempLight != null) m.put("temp_light", v.tempLight);
                if (v.tempDmd != null) m.put("temp_dmd", v.tempDmd);
                if (v.tempSoc != null) m.put("temp_soc", v.tempSoc);
                if (v.tofMm != null) m.put("tof_mm", v.tofMm);
            }
            last = m;
            at = now;
            return m;
        }
    }
}
