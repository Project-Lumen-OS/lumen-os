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
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.sensors.SensorItem;
import org.lumen.sensors.SensorPanel;
import org.lumen.sensors.SensorReader;
import org.lumen.sensors.SensorValues;
import org.lumen.signal.SignalFormat;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalReader;
import org.lumen.signal.SignalValues;

/**
 * Core's capabilities "signal" and "sensors" on every model: the readers the
 * family already gave its signal panel and sensor card (lumen-signal SignalReader, lumen-sensors SensorReader), so a
 * module reads exactly what those panels show through the same HAL reads, never a call of its own. One read at most
 * every {@link #MIN_MS} (a faster ask gets the last values): reads cost the vendor service time.
 */
final class ReadingCaps {
    static final long MIN_MS = 1000;
    private static final long WAIT_MS = 1500;

    private ReadingCaps() {}

    /** Both capabilities; each finds the family's reader when asked (the panels install theirs at app start). */
    static void install() {
        LumenCore.capability(CoreProtocol.CAP_SIGNAL, new Signal());
        LumenCore.capability(CoreProtocol.CAP_SENSORS, new Sensors());
    }

    static <T> T await(java.util.function.Consumer<java.util.function.Consumer<T>> read) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> out = new AtomicReference<>();
        new Handler(Looper.getMainLooper()).post(() -> read.accept(v -> {
            out.set(v);
            done.countDown();
        }));
        done.await(WAIT_MS, TimeUnit.MILLISECONDS);
        return out.get();
    }

    /** The receiver report (HdmiRxBridge) is asked again at most this often, and only when the signal changed. */
    static final long RX_MS = 5000;

    static final class Signal implements CoreCalls.Capability {
        private Map<String, Object> last;
        private long at = -1;
        /**
         * The HDMI receiver's own report (lumen-signal HdmiRxInfo through the image's lumen_hdmirx bridge, where the
         * image has it): asked in the background on a signal change only (the HB's read stalls the picture about 0.4 s),
         * kept for the signal it was read on.
         */
        private volatile org.lumen.signal.HdmiRxInfo rx;
        private volatile String rxFor = "", rxAsked = "";
        private volatile long rxAt = -1;
        private final java.util.concurrent.ExecutorService rxThread = java.util.concurrent.Executors.newSingleThreadExecutor(t -> {
            Thread th = new Thread(t, "LumenCoreRx");
            th.setDaemon(true);
            return th;
        });

        /** The receiver's fields of this signal when read; a changed signal (HDMI only) asks the bridge once. */
        private void receiver(Map<String, Object> m, String key, long now) {
            org.lumen.signal.HdmiRxInfo x = rx;
            if (x != null && key.equals(rxFor)) receiverFields(m, x);
            if (m.get("port") instanceof Integer && (Integer) m.get("port") < 0) return;
            if (key.equals(rxFor) || key.equals(rxAsked) || (rxAt >= 0 && now - rxAt < RX_MS)) return;
            rxAsked = key;
            rxAt = now;
            rxThread.execute(() -> {
                try {
                    org.lumen.signal.HdmiRxInfo got = org.lumen.signal.HdmiRxBridge.readNow();
                    if (got != null) {
                        rx = got;
                        rxFor = key;
                    }
                } catch (Exception e) {
                    android.util.Log.w("LumenCore", "receiver report: " + e);
                }
            });
        }

        @Override public String[] verbs() { return SignalPanel.reader() == null ? new String[0] : new String[] {"info"}; }

        @Override public Map<String, String> limits() {
            Map<String, String> m = new LinkedHashMap<>();
            SignalReader r = SignalPanel.reader();
            if (r == null) return m;
            m.put("min_ms", String.valueOf(MIN_MS));
            List<String> items = new ArrayList<>();
            for (SignalItem i : r.items()) items.add(i.name().toLowerCase(java.util.Locale.ROOT));
            m.put("items", String.join(",", items));
            return m;
        }

        @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client)
                throws Exception {
            SignalReader r = SignalPanel.reader();
            if (!"info".equals(verb) || r == null) return null;
            long now = android.os.SystemClock.uptimeMillis();
            if (last != null && at >= 0 && now - at < MIN_MS) return last;
            List<SignalItem> items = new ArrayList<>();
            for (SignalItem i : r.items()) if (i.hal) items.add(i);
            int port = r.hdmiPort();
            SignalValues v = await(cb -> r.read(items, port, cb::accept));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("port", port);
            if (v != null) {
                m.put("width", v.width);
                m.put("height", v.height);
                m.put("rate_centi", v.rateCenti);
                if (v.hdrType != null) m.put("hdr_type", v.hdrType);
                String hdr = v.hdrType == null ? null : SignalFormat.hdrKey(v.hdrType);
                if (hdr != null) m.put("hdr", hdr);                 // the panel's token (hdr_sdr ...): the network API
                OverlayCaps.signalRead(v.hdrType);              // the frames feed's transfer follows every read
                if (v.interlaced != null) m.put("interlaced", v.interlaced);
                if (v.dvi != null) m.put("dvi", v.dvi);
                if (v.vrr != null) m.put("vrr", v.vrr);
                if (v.allm != null) m.put("allm", v.allm);
                if (v.game != null) m.put("game", v.game);
                if (v.range != null) m.put("range", v.range);
                if (v.dvMode != null) m.put("dv_mode", v.dvMode);
                m.put("chip_width", v.chipWidth);
                m.put("chip_height", v.chipHeight);
                m.put("chip_rate_centi", v.chipRateCenti);
                receiver(m, port + "|" + v.width + "x" + v.height + "@" + v.rateCenti + "|" + v.hdrType, now);
            }
            last = m;
            at = now;
            return m;
        }
    }

    /**
     * The receiver's fields into a signal.info answer (Core API level 9, for the picture dashboards): format, depth,
     * colorimetry, quant, eotf, master_max, master_min, max_cll, max_fall, each only when the report has it; a new
     * signal asks the bridge once in the background (at most every RX_MS), so the fields come with a later answer.
     */
    private static void receiverFields(Map<String, Object> m, org.lumen.signal.HdmiRxInfo x) {
        if (x.format != null) m.put("format", x.format);
        if (x.depth > 0) m.put("depth", x.depth);
        if (x.colorimetry != null) m.put("colorimetry", x.colorimetry);
        if (x.quant != null) m.put("quant", x.quant);
        if (x.eotf >= 0) m.put("eotf", x.eotf);
        if (x.masterMax > 0) m.put("master_max", x.masterMax);
        if (x.masterMin > 0) m.put("master_min", x.masterMin);
        if (x.maxCll > 0) m.put("max_cll", x.maxCll);
        if (x.maxFall > 0) m.put("max_fall", x.maxFall);
    }

    static final class Sensors implements CoreCalls.Capability {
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
