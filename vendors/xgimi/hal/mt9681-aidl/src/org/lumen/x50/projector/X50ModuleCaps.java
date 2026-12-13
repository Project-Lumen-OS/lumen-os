// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.lumen.aipq.FrameStats;
import org.lumen.projector.dble.DbleLease;
import org.lumen.projector.frames.FrameHub;

/**
 * What the MT9681 family gives Lumen Store modules beyond the menu (lumen-core CoreCalls.Capability,
 * the design notes): "frames", numbers of the frame on screen from ONE capture thread for every
 * module ({@link FrameHub} over MediaTek's stock VSS service through the family's one HAL client, its Capture =
 * VssFrames), never the frame itself; and "dble", the vendor's dynamic black off at runtime as a lease per module
 * ({@link DbleLease}: X50DynamicLight's RAM mark, the stored DBLE choice never changes; no new HAL call), with the user's
 * DBLE strength (DbleStrength).
 *
 * <p>frames verbs: "info" (capture size, pace, the DBLE strength), "lit" (the lit pixels under a black level: Turn off
 * light on black frames), "stats" (mean, bright end, rows between bars, luma histogram: Dynamic laser; the peak and the
 * white count of the dynamic black model: ClipGuard), "level" (level 1: the peak alone), "close". Every answer of a
 * frame carries its number ("seq"), its age ("age_ms") and what the capture took ("capture_ms"); each call answers the
 * first frame newer than the last one this module got (it waits for it, at most FrameHub.WAIT_MS). Each good frame
 * renews the module's light lease (LightGovernor.renew). Both capabilities are leases: a client that stops calling
 * for {@link #LEASE_MS} or dies is dropped (the capture closes with its last client; its DBLE hold ends, DBLE comes
 * back with the last holder). While Dynamic laser holds DBLE (it asks as the owner) "dble.off" of another module
 * answers busy. Plain Java: App registers the two verb sets as CoreCalls capabilities.
 */
final class X50ModuleCaps {
    static final long LEASE_MS = FrameHub.LEASE_MS;
    /** The bar luma and the subtitle band of "level" (dynamic_light.tsv: bar_luma 24, subtitle 120). */
    static final int LEVEL_BAR = 24, LEVEL_SUBTITLE = 120;

    private final FrameHub hub;
    private final DbleLease dble;
    private final Consumer<Object> renew;
    private final BooleanSupplier userOff;
    private final Supplier<String> strength;
    private final java.util.function.LongSupplier clock;

    /**
     * @param renew    a module's good frame renews its light lease (LightGovernor.renew)
     * @param userOff  the user's own Turn off screen holds the light off (lit answers it: one call per frame)
     * @param strength the user's DBLE strength, "low" / "high" / "" (DbleStrength)
     */
    X50ModuleCaps(FrameHub hub, DbleLease dble, java.util.function.LongSupplier clock, Consumer<Object> renew,
            BooleanSupplier userOff, Supplier<String> strength) {
        this.hub = hub;
        this.dble = dble;
        this.clock = clock;
        this.renew = renew;
        this.userOff = userOff;
        this.strength = strength;
    }

    /** The family's Dble: X50DynamicLight's runtime off and back with its mark. */
    static DbleLease.Dble vendorDble() {
        return new DbleLease.Dble() {
            @Override public void off() { X50DynamicLight.dbleOff(); }

            @Override public void back() { X50DynamicLight.dbleBack(); }
        };
    }

    static String[] frameVerbs() { return new String[] {"info", "lit", "stats", "level", "close"}; }

    Map<String, String> frameLimits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("width", String.valueOf(hub.width()));
        m.put("height", String.valueOf(hub.height()));
        m.put("hist_bins", String.valueOf(FrameStats.BINS));
        m.put("zones", "0");
        m.put("lease_ms", String.valueOf(LEASE_MS));
        m.put("raw", "never");
        m.put("rate", "pace");
        m.put("pace_ms", String.valueOf(FrameHub.PACE_MS));
        m.put("wait_ms", String.valueOf(FrameHub.WAIT_MS));
        m.put("per_frame", "after,seq,age_ms,capture_ms,mean,peak,white,area,high,hist");
        return m;
    }

    /** "frames": one verb for {@code client}; null = no such verb. */
    Map<String, Object> frames(String verb, Map<String, Object> args, Object client) throws Exception {
        Map<String, Object> r = new HashMap<>();
        switch (verb) {
            case "info":
                r.put("width", hub.width());
                r.put("height", hub.height());
                r.put("pace_ms", (int) FrameHub.PACE_MS);
                r.put("dble_level", strength.get());
                return r;
            case "lit": {
                FrameHub.Frame f = hub.lit(client, arg(args, "black", 16), arg(args, "noise_max", 64), arg(args, "allowance", 0),
                        after(args));
                r.put("lit", f == null ? -1 : f.lit);
                r.put("user_off", userOff.getAsBoolean());
                if (f != null) {
                    frameKeys(r, f);
                    renew.accept(client);
                }
                return r;
            }
            case "stats": {
                FrameHub.Frame f = hub.stats(client, arg(args, "bar", LEVEL_BAR), arg(args, "subtitle", LEVEL_SUBTITLE), after(args));
                if (f == null) return r;
                FrameStats s = f.stats;
                frameKeys(r, f);
                r.put("peak", s.peak);
                r.put("white", s.white);
                r.put("area", s.area);
                r.put("mean", s.mean);
                r.put("high", s.high);
                r.put("top", s.top);
                r.put("bottom", s.bottom);
                r.put("hist", s.hist.clone());
                r.put("pixels", s.pixels);
                renew.accept(client);
                return r;
            }
            case "level": {
                FrameHub.Frame f = hub.stats(client, LEVEL_BAR, LEVEL_SUBTITLE, after(args));
                r.put("level", f == null ? -1 : f.stats.peak);
                if (f != null) {
                    frameKeys(r, f);
                    renew.accept(client);
                }
                return r;
            }
            case "close":
                hub.close(client);
                return r;
            default:
                return null;
        }
    }

    /** The frame's number, age and capture time into an answer. */
    private void frameKeys(Map<String, Object> r, FrameHub.Frame f) {
        r.put("seq", f.seq);
        r.put("age_ms", (int) Math.max(0, clock.getAsLong() - f.at));
        r.put("capture_ms", f.captureMs);
    }

    /**
     * "dble" of {@code client}: "off" (renewed while called; {@code owner=1}: the module drives the laser and owns DBLE;
     * "busy" when an owner holds it) and "back" (this module's hold ends); null = no such verb. Every answer carries
     * "dble_ms" (the vendor's last DBLE call) and "dble_level" (the user's DBLE strength).
     */
    Map<String, Object> dble(String verb, Map<String, Object> args, Object client) {
        Map<String, Object> r = new HashMap<>();
        if ("off".equals(verb)) {
            boolean held = dble.off(client, arg(args, "owner", 0) == 1 || Boolean.TRUE.equals(args == null ? null : args.get("owner")));
            r.put("busy", !held);
            r.put("held", held);
        } else if ("back".equals(verb)) {
            dble.back(client);
        } else {
            return null;
        }
        r.put("dble_ms", dble.dbleMs());
        r.put("dble_level", strength.get());
        return r;
    }

    /** A module's session ended or it died: its DBLE hold ends (DBLE back only with the last holder). */
    void dbleGone(Object client) { dble.back(client); }

    /** A module lets go of the capture (its death): the capture closes with its last client. */
    void closeFor(Object client) { hub.close(client); }

    /** The leases' watchdog (every second). */
    void tick() {
        hub.tick();
        dble.tick();
    }

    boolean held() { return dble.held(); }

    boolean capturing() { return hub.capturing(); }

    private static int arg(Map<String, Object> args, String key, int none) {
        Object v = args == null ? null : args.get(key);
        return v instanceof Integer ? (Integer) v : v instanceof Long ? (int) (long) (Long) v : none;
    }

    /** "after": the module's last frame number (a newer frame is answered); none: the last frame this session got. */
    private static long after(Map<String, Object> args) {
        Object v = args == null ? null : args.get("after");
        return v instanceof Long ? (Long) v : v instanceof Integer ? (Integer) v : -1L;
    }
}
