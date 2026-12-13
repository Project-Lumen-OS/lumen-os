// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * One Auto 3D step over Lumen Core (plain Java, host tested): called about once a second by the run service. Facts per
 * step: the signal on screen (Core's capability signal: the HDMI input and its size, the projector's cheap reading),
 * the HDMI receiver's 3D facts (Core's stereo.receiver: on a signal change, again {@link #RX_SECOND_MS} later, and every
 * {@link #RX_EVERY_MS} where Core says a periodic read is cheap), the projector's 3D mode (stereo.info). Detection and
 * the debounce are {@link Detection} and {@link Auto3d}; this class reads, asks Core and reports. Core owns the vendor
 * call, the stock refusals and the kill switch; turning off is Core's stereo.back (only the mode Auto 3D set goes off).
 */
public final class Driver {
    /** Lumen Core as Auto 3D reads it (CoreReads over the module's link; a fake in the tests). */
    public interface Reads {
        long nowMs();

        /** The signal on screen: {hdmi port (0 = no HDMI input on screen), width, height, rate 1/100 Hz, interlaced 0|1}. */
        int[] signal();

        /** The receiver's reading: {width, height, interlaced 0|1, 3D_Structure or -1}; null = none now. */
        int[] receiver();

        /** True where Core has the receiver; {@link #receiverPeriodic}: a read on a timer is cheap there. */
        boolean hasReceiver();

        boolean receiverPeriodic();

        /** The 3D modes the projector takes (Core's tokens). */
        List<String> modes();

        /** The projector's mode now (Core's token), null = unknown. */
        String mode();

        /** Asks for a mode: null = on screen, else Core's reason. */
        String set(String token);

        /** The mode Auto 3D set goes off (Core: only while it still shows). */
        void back();
    }

    /** Where the notices and the log lines go. */
    public interface Out {
        void notice(String stringName);

        void line(String s);
    }

    static final long RX_SECOND_MS = 2_000, RX_EVERY_MS = 5_000;

    private final Reads r;
    private final Out out;
    private Auto3d auto;
    private String key = "";
    private int[] rx;
    private long rxSecondAt = -1, rxNextAt = -1;

    public Driver(Reads reads, Out out) {
        this.r = reads;
        this.out = out;
    }

    public Auto3d.State state() { return auto == null ? Auto3d.State.IDLE : auto.state(); }

    public Mode3d owned() { return auto == null ? null : auto.owned(); }

    /** The modes Auto 3D may switch to on this projector (Core's answer). */
    static Set<Mode3d> supported(List<String> modes) {
        Set<Mode3d> s = EnumSet.noneOf(Mode3d.class);
        if (modes == null) return Collections.unmodifiableSet(s);
        for (String t : modes) {
            Mode3d m = Mode3d.of(t);
            if (m == Mode3d.SBS || m == Mode3d.TB || m == Mode3d.FRAME_PACKING) s.add(m);
        }
        return Collections.unmodifiableSet(s);
    }

    /** One step. {@code enabled} = the row is on; off releases the mode Auto 3D owns. */
    public synchronized void tick(boolean enabled) {
        if (auto == null) auto = new Auto3d(supported(r.modes()));
        long now = r.nowMs();
        int[] sig = r.signal();
        boolean hdmi = sig != null && sig.length >= 5 && sig[0] > 0;
        String k = hdmi ? sig[0] + ":" + sig[1] + "x" + sig[2] + (sig[4] == 1 ? "i" : "p") + "@" + sig[3] : "-";
        if (!k.equals(key)) {
            key = k;
            rx = null;                                           // a reading of the old signal never counts for the new one
            rxNextAt = now;
            rxSecondAt = now + RX_SECOND_MS;
        }
        if (enabled && hdmi && r.hasReceiver() && rxNextAt >= 0 && now >= rxNextAt) {
            int[] x = r.receiver();
            if (x != null) rx = x;
            if (rxSecondAt >= 0 && now >= rxSecondAt) rxSecondAt = -1;
            rxNextAt = rxSecondAt >= 0 ? rxSecondAt : r.receiverPeriodic() ? now + RX_EVERY_MS : -1;
        }
        Detection det;
        if (!hdmi) det = Detection.UNKNOWN;
        else if (sig[1] > 0 && sig[2] > 0) det = Detection.of(rx != null, rx == null ? -1 : rx[3], sig[1], sig[2], sig[4] == 1);
        else if (rx != null) det = Detection.of(true, rx[3], rx[0], rx[1], rx[2] == 1);
        else det = Detection.UNKNOWN;
        Mode3d projector = Mode3d.of(r.mode());
        Auto3d.State before = auto.state();
        Auto3d.Action a = auto.step(new Auto3d.Obs(now, enabled, hdmi, det, projector));
        apply(a, now);
        if (!a.none() || before != auto.state()) {
            out.line("auto3d in=" + k + " det=" + det + " 3d=" + projector + " " + before + ">" + auto.state()
                    + (a.none() ? "" : " " + a));
        }
    }

    /** The row went off or the service stops: the mode Auto 3D owns goes off. */
    public synchronized void stop() {
        if (auto != null && auto.owned() != null) {
            r.back();
            out.notice(Auto3d.T_OFF);
        }
        auto = null;
        key = "";
        rx = null;
    }

    private void apply(Auto3d.Action a, long now) {
        if (a.set == Mode3d.OFF) {
            r.back();
        } else if (a.set != null) {
            String why = r.set(a.set.token);
            Auto3d.Action done = auto.applied(a.set, why == null, why, now);
            if (done.set == Mode3d.OFF) r.back();
            if (done.toast != null) out.notice(done.toast);
        }
        if (a.toast != null) out.notice(a.toast);
    }
}
