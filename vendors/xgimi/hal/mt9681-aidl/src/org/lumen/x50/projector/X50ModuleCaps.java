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
 * answers busy. "feed" (Core API level 9): the analysis feed of the same capture for the picture HUD and the overlay
 * modules (FrameHub.feed, org.lumen.core.FrameFeed: histogram, max, APL, P99.5, peak, the 160 x 90 luma and 80 x 45
 * chroma thumbnails when asked), never a full frame, read-only (no light lease renewed). Plain Java: Mt9681Light registers the
 * two verb sets as CoreCalls capabilities.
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
    private final Supplier<String> transfer;

    /**
     * @param renew    a module's good frame renews its light lease (LightGovernor.renew)
     * @param userOff  the user's own Turn off screen holds the light off (lit answers it: one call per frame)
     * @param strength the user's DBLE strength, "low" / "high" / "" (DbleStrength)
     * @param transfer the signal's transfer for the feed ("sdr", "pq", "hlg", "" unknown; Core's last signal read)
     */
    X50ModuleCaps(FrameHub hub, DbleLease dble, java.util.function.LongSupplier clock, Consumer<Object> renew,
            BooleanSupplier userOff, Supplier<String> strength, Supplier<String> transfer) {
        this.transfer = transfer;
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

    static String[] frameVerbs() { return new String[] {"info", "lit", "stats", "level", "feed", "close"}; }

    /** The feed's thumbnails and pace (CoreProtocol FEED_W, FEED_H, FEED_MS). */
    static final int FEED_W = org.lumen.core.FrameFeed.W, FEED_H = org.lumen.core.FrameFeed.H;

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
        m.put("feed_ms", String.valueOf(FrameHub.FEED_MS));
        m.put("feed_point", String.valueOf(hub.feedPoint()));
        m.put("feed_w", String.valueOf(FEED_W));
        m.put("feed_h", String.valueOf(FEED_H));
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
            case "feed":
                return feed(args, client);
            case "close":
                hub.close(client);
                return r;
            default:
                return null;
        }
    }

    /**
     * frames.feed: {@code want} (String[]: "stats", "luma", "chroma"; the stats always come), {@code after},
     * {@code wait_ms} (default 300, at most 600). Every answer: seq (the module's own last when none came), feed_ms,
     * transfer; the capture gives none: refused = "secure" | "no_video" (absent: the next one is only not there yet).
     */
    private Map<String, Object> feed(Map<String, Object> args, Object client) throws InterruptedException {
        Object w = args == null ? null : args.get("want");
        java.util.List<String> want = w instanceof String[] ? java.util.Arrays.asList((String[]) w) : java.util.List.of();
        boolean luma = want.contains("luma"), chroma = want.contains("chroma");
        FrameHub.Frame f = hub.feed(client, luma || chroma, after(args), arg(args, "wait_ms", (int) FrameHub.WAIT_MS));
        Map<String, Object> r = new HashMap<>();
        r.put("feed_ms", (int) FrameHub.FEED_MS);
        r.put("transfer", transfer.get());
        r.put("point", hub.feedPoint());                     // the capture point of these frames (VSS 8: before the OSD)
        r.put("osd", hub.feedOsd());                         // true: Lumen's own UI is blended into them
        if (f == null) {
            r.put("seq", after(args) >= 0 ? after(args) : hub.feedSeen(client));
            String why = hub.refused();
            if (!why.isEmpty()) r.put("refused", why);
            return r;
        }
        org.lumen.core.FrameFeed d = f.feed;
        frameKeys(r, f);
        r.put("hist", d.hist.clone());
        r.put("max", d.max);
        r.put("peak", d.peak);
        r.put("apl", d.apl);
        r.put("p995", d.p995);
        r.put("pixels", d.pixels);
        r.put("dble_level", strength.get());
        if (luma || chroma) {
            r.put("fw", FEED_W);
            r.put("fh", FEED_H);
        }
        if (luma) r.put("luma", d.luma.clone());
        if (chroma) {
            r.put("cb", d.cb.clone());
            r.put("cr", d.cr.clone());
        }
        return r;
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
