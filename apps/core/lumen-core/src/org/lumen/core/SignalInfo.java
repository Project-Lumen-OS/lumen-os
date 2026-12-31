// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.signal.HdmiRxInfo;
import org.lumen.signal.Need;
import org.lumen.signal.Rate;
import org.lumen.signal.Signal;
import org.lumen.signal.SignalFormat;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalState;

/**
 * signal.info: the projector's one signal state (lumen-signal SignalState) in the words of the Core API. What a module
 * reads is what the signal panel shows. Plain Java, no copy and no rule of its own.
 */
public final class SignalInfo {
    /** A source can change its colour format or depth without any sign: an open report is checked again this seldom. */
    static final long RECHECK_MS = 60_000L;
    /** What is named one by one is asked for seldom, and then it has to be of now. */
    static final long NAMED_MS = 1_000L;

    private SignalInfo() {}

    /**
     * What the answer needs while modules ask for it, about once a second each. {@code costly}: a receiver report stalls
     * this model's picture, so one per signal has to do.
     */
    static Need need(boolean costly) {
        return Need.of(2_000, SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.VIDEO, SignalItem.PANEL)
                .and(4_000, SignalItem.VRR, SignalItem.ALLM, SignalItem.GAME)
                .and(10_000, SignalItem.RANGE, SignalItem.DV_MODE, SignalItem.CHIP, SignalItem.CHIP_RATE, SignalItem.SCREEN)
                .and(costly ? Need.ONCE : RECHECK_MS, SignalItem.HDMI_FORMAT)
                .localHdr();
    }

    /** One answer for {@code client}, which keeps the state awake while it comes back; at the latest after {@code waitMs}. */
    public static Map<String, Object> of(SignalState s, Object client, long waitMs) throws InterruptedException {
        return of(s.follow(client, need(s.costlyReceiver()), waitMs));
    }

    /**
     * Only the items that {@code want} names (their tokens, level 19), and what is known besides. Nothing else is read for it and nothing is kept fresh after it, so a
     * module that wants to know one thing during a whole film costs one call of the vendor each time.
     */
    public static Map<String, Object> named(SignalState s, String[] want, long waitMs) throws InterruptedException {
        SignalItem[] items = Arrays.stream(want).map(SignalItem::of).filter(Objects::nonNull).toArray(SignalItem[]::new);
        return of(s.read(Need.of(NAMED_MS, items).localHdr(), waitMs));
    }

    /** The answer. Every key but port, the sizes and the two 1/100 Hz rates is there only when it is known. */
    static Map<String, Object> of(Signal s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(CoreProtocol.KEY_PORT, s.port);
        m.put(CoreProtocol.KEY_WIDTH, s.width);
        m.put(CoreProtocol.KEY_HEIGHT, s.height);
        Rate rate = rate(s);
        m.put(CoreProtocol.KEY_RATE_CENTI, rate.centi());
        if (rate.known()) m.put(CoreProtocol.KEY_RATE_MILLI, rate.milli);
        if (s.videoRate.known()) m.put(CoreProtocol.KEY_VIDEO_MILLI, s.videoRate.milli);
        if (s.panelRate.known()) m.put(CoreProtocol.KEY_PANEL_HZ, s.panelRate.milli / Rate.WHOLE_HZ);
        if (s.screenRate.known()) m.put(CoreProtocol.KEY_ANDROID_CENTI, s.screenRate.centi());
        Integer type = s.hdrType();
        put(m, CoreProtocol.KEY_HDR_TYPE, type);
        put(m, "hdr", type == null ? null : SignalFormat.hdrKey(type));      // the panel's token (hdr_sdr ...): the network API
        put(m, CoreProtocol.KEY_INTERLACED, s.interlaced);
        put(m, "dvi", s.dvi);
        put(m, "vrr", s.vrr);
        put(m, "allm", s.allm);
        put(m, CoreProtocol.KEY_GAME, s.game);
        put(m, CoreProtocol.KEY_HGIG, s.hgig);
        put(m, "range", s.range);
        put(m, "dv_mode", s.dvMode);
        m.put("chip_width", s.chipWidth);
        m.put("chip_height", s.chipHeight);
        m.put("chip_rate_centi", s.chipRate.centi());
        if (s.receiver != null) receiver(m, s.receiver);
        return m;
    }

    /**
     * The input's rate for who needs a number now: the one that shows, else what the last read stands for (a new rate
     * that waits for its confirmation, moving reads under VRR). Never the film's rate of an app.
     */
    static Rate rate(Signal s) {
        if (s.rate.known()) return s.rate;
        Rate nominal = s.measuredRate.nominal();
        return nominal.known() ? nominal : s.measuredRate;
    }

    /** What the HDMI receiver reports itself (level 9), each only when the report has it; it comes with a later answer. */
    private static void receiver(Map<String, Object> m, HdmiRxInfo x) {
        put(m, "format", x.format);
        if (x.depth > 0) m.put("depth", x.depth);
        put(m, "colorimetry", x.colorimetry);
        put(m, "quant", x.quant);
        if (x.eotf >= 0) m.put("eotf", x.eotf);
        if (x.masterMax > 0) m.put("master_max", x.masterMax);
        if (x.masterMin > 0) m.put("master_min", x.masterMin);
        if (x.maxCll > 0) m.put("max_cll", x.maxCll);
        if (x.maxFall > 0) m.put("max_fall", x.maxFall);
    }

    private static void put(Map<String, Object> m, String key, Object v) {
        if (v != null) m.put(key, v);
    }
}
