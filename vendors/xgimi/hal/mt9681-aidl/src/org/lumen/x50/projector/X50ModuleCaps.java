// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import org.lumen.aipq.DynamicLightRun;
import org.lumen.aipq.FrameStats;

/**
 * What the MT9681 family gives Lumen Store modules beyond the menu (lumen-core CoreCalls.Capability), for the ClipGuard
 * module (apps/modules/clipguard): "frames.level", the level of the brightest 0.05 % of the latest captured frame (the
 * frame source of Dynamic laser and Full frame to black, one VSS session: FrameStats.bright), and "dble.off" /
 * "dble.back", the vendor's dynamic black off at runtime with the state it had marked first, then given back
 * (X50DynamicLight's RAM mark: the stored DBLE choice never changes; no new HAL call). Both are leases: a client that
 * stops calling for {@link #LEASE_MS} gets the capture closed and DBLE back, and so does one that dies. While Dynamic
 * laser runs it owns DBLE: "dble.off" answers busy. Plain Java: App wraps the two verb sets as CoreCalls capabilities
 * (a client gone = {@link #closeFrames} / {@link #back}).
 */
final class X50ModuleCaps {
    static final long LEASE_MS = 3000L;
    /** The bright area a TITAN's DBLE counts: 5 parts per ten thousand (0.05 %, FenceMan's measurement). */
    static final int DBLE_AREA = 5;

    /** The vendor's dynamic black as the leases use it. */
    interface Dble {
        void off();

        void back();

        /** Another Lumen option holds DBLE now (Dynamic laser). */
        boolean busy();
    }

    private final DynamicLightRun.Frames frames;
    private final Dble dble;
    private final Executor hal;
    private final LongSupplier clock;
    private boolean open, dbleOff;
    private long framesAt, dbleAt;

    X50ModuleCaps(DynamicLightRun.Frames frames, Dble dble, Executor hal, LongSupplier clock) {
        this.frames = frames;
        this.dble = dble;
        this.hal = hal;
        this.clock = clock;
    }

    /** The family's Dble: X50DynamicLight's runtime off and back with its mark, busy while Dynamic laser runs. */
    static Dble vendorDble() {
        return new Dble() {
            @Override public void off() { X50DynamicLight.dbleOff(); }

            @Override public void back() { X50DynamicLight.dbleBack(); }

            @Override public boolean busy() { return X50DynamicLight.on(); }
        };
    }

    /** "frames": verb "level"; null = no such verb. */
    Map<String, Object> frames(String verb) throws Exception {
        if (!"level".equals(verb)) return null;
        Map<String, Object> r = new HashMap<>();
        r.put("level", level());
        return r;
    }

    /** "dble": verbs "off" (renewed while called; "busy" when another option holds DBLE) and "back"; null = no such verb. */
    Map<String, Object> dble(String verb) {
        Map<String, Object> r = new HashMap<>();
        if ("off".equals(verb)) r.put("busy", !off());
        else if ("back".equals(verb)) back();
        else return null;
        return r;
    }

    synchronized int level() throws Exception {
        framesAt = clock.getAsLong();
        if (!open) open = frames.open();
        if (!open) return -1;
        FrameStats s = frames.next();
        return s == null ? -1 : s.bright(DBLE_AREA);
    }

    /** DBLE off for the lease; false when another option holds it. */
    synchronized boolean off() {
        if (dble.busy()) return false;
        dbleAt = clock.getAsLong();
        if (!dbleOff) {
            dbleOff = true;
            hal.execute(dble::off);
        }
        return true;
    }

    synchronized void back() {
        if (!dbleOff) return;
        dbleOff = false;
        hal.execute(dble::back);
    }

    synchronized void closeFrames() {
        if (open) frames.close();
        open = false;
    }

    /** The leases' watchdog (every second): an idle client's capture closes, its DBLE comes back. */
    synchronized void tick() {
        long now = clock.getAsLong();
        if (open && now - framesAt > LEASE_MS) closeFrames();
        if (dbleOff && now - dbleAt > LEASE_MS) back();
    }

    synchronized boolean held() { return dbleOff; }

    synchronized boolean capturing() { return open; }
}
