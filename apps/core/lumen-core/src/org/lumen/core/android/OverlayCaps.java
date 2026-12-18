// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.lumen.core.CoreCalls;
import org.lumen.core.HudCap;
import org.lumen.core.LightGovernor;
import org.lumen.core.OverlayCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.ui.CoreOverlay;

/**
 * Core API level 9 on a unit: the capabilities "overlay" (OverlayCap:
 * one module card at a time) and "hud" (HudCap: the picture HUD and the modules' fields), drawn by the projector app's
 * one passive overlay window (CoreOverlay), hidden while a Lumen panel, a tool screen or the screen saver is up or the
 * screen is off; and the HUD's own readings while its row is on: the signal type (the family's signal reader, the
 * "signal" capability, at most once a second), APL and P99.5 (the one capture's analysis feed, "frames.feed", where the
 * family has it) and the light level (LightGovernor's read of the user's light or a module's dim; a READ, never a write).
 * The HUD never writes a picture, light or DBLE setting. Every family: what it cannot read is left out of the line.
 */
final class OverlayCaps {
    private static final String TAG = "LumenHud";
    /** The HUD's pace (CoreProtocol.CARD_RATE_MS): one reading and at most one redraw every 250 ms. */
    static final long TICK_MS = CoreProtocol.CARD_RATE_MS;
    /** The signal type is read at most once a second (ReadingCaps.MIN_MS). */
    static final long SIGNAL_MS = ReadingCaps.MIN_MS;
    /** The HUD itself as a client of the frames feed (its lease, its own last frame). */
    private static final Object HUD_CLIENT = new CoreCalls.Caller(false, true, "lumen-hud");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ScheduledExecutorService LOOP = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LumenHud");
        t.setDaemon(true);
        return t;
    });
    static final HudCap HUD = new HudCap(CoreHolder.EVENTS, SystemClock::uptimeMillis);
    private static volatile OverlayCap sCards;
    private static volatile CoreOverlay sScreen;
    private static volatile String sHiddenBy = "";
    private static ScheduledFuture<?> sTick;
    /** The last signal read: its hdr_type (null unknown) and when (uptime ms, -1 never). */
    private static volatile Integer sHdr;
    private static volatile long sHdrAt = -1, sAskAt = -1;
    private static long sSignalAt = -1, sFeedSeq = -1, sFeedAt = -1;
    private static int sApl = -1, sP995 = -1;

    private OverlayCaps() {}

    /** Both capabilities and the overlay window's hide signal; the HUD on when its row was left on. Main thread. */
    static void install(Context app, ModuleRuns runs) {
        CoreOverlay screen = CoreOverlay.get(app);
        sScreen = screen;
        sCards = new OverlayCap(SystemClock::uptimeMillis, client -> client instanceof CoreCalls.Caller
                && ((CoreCalls.Caller) client).pkg != null && runs.running(((CoreCalls.Caller) client).pkg),
                card -> MAIN.post(() -> screen.card(card)));
        LumenCore.capability(CoreProtocol.CAP_OVERLAY, sCards);
        LumenCore.capability(CoreProtocol.CAP_HUD, HUD);
        screen.watch(by -> {                                    // a panel, a tool screen, the screen saver, screen off
            sHiddenBy = by;
            OverlayCap c = sCards;
            if (c != null) c.setHidden(by);
            if (!by.isEmpty()) screen.line(null);                // the HUD goes at once, back with the next tick
        });
        hud(org.lumen.projector.panel.HudSwitch.on(app));
    }

    /** The user's "Picture HUD" row (FeatureWatch, the stored value at start): the HUD and its readings on or off. */
    static synchronized void hud(boolean on) {
        HUD.setOn(on);
        if (on && sTick == null) {
            sTick = LOOP.scheduleWithFixedDelay(OverlayCaps::tick, 0, TICK_MS, TimeUnit.MILLISECONDS);
        } else if (!on && sTick != null) {
            sTick.cancel(false);
            sTick = null;
            LOOP.execute(OverlayCaps::stopped);
        }
    }

    /** The HUD went off: its frames lease ends at once, the line goes. HUD thread. */
    private static void stopped() {
        CoreCalls.Capability frames = CoreHolder.CAPABILITIES.get(CoreProtocol.CAP_FRAMES);
        try {
            if (frames != null) frames.clientGone(HUD_CLIENT);
        } catch (RuntimeException e) {
            Log.w(TAG, "frames close: " + e);
        }
        sFeedSeq = -1;
        sApl = sP995 = -1;
        CoreOverlay s = sScreen;
        if (s != null) MAIN.post(() -> s.line(null));
    }

    /** One HUD step: the readings, the line, a redraw only when it changed (HudCap.draw). HUD thread. */
    private static void tick() {
        try {
            long now = SystemClock.uptimeMillis();
            String by = sHiddenBy;
            CoreOverlay s = sScreen;
            if (s == null) return;
            if (!by.isEmpty()) {                                 // under a menu or the screen off: no reads at all
                HUD.draw(null, true, now);                       // (the feed's lease lapses, the capture may stop)
                return;
            }
            if (now - sSignalAt >= SIGNAL_MS) {
                sSignalAt = now;
                readSignal();
            }
            feed(now);
            String line = HUD.line(new HudCap.Reading(HudCap.signalName(sHdr), sApl, sP995, light(), lightFull()), now);
            if (!HUD.shows(line, false)) {
                HUD.draw(line, false, now);                      // forgets the drawn text: back at once when it may
                MAIN.post(() -> s.line(null));
            } else if (HUD.draw(line, false, now)) {
                MAIN.post(() -> s.line(line));
            }
        } catch (Throwable t) {
            Log.w(TAG, "tick: " + t);
        }
    }

    /** The family's signal reader through the "signal" capability (its own one read a second at most). */
    private static void readSignal() {
        CoreCalls.Capability c = CoreHolder.CAPABILITIES.get(CoreProtocol.CAP_SIGNAL);
        if (c == null) return;
        try {
            Map<String, Object> r = c.call("info", new HashMap<>(), HUD_CLIENT);
            Object t = r == null ? null : r.get("hdr_type");
            signalRead(t instanceof Integer ? (Integer) t : null);
        } catch (Exception e) {
            Log.w(TAG, "signal: " + e);
        }
    }

    /** A signal read of anyone (the HUD, a module's signal.info): the feed's transfer follows it. */
    static void signalRead(Integer hdrType) {
        sHdr = hdrType;
        sHdrAt = SystemClock.uptimeMillis();
    }

    /** The feed's numbers for the line (frames.feed of the one capture, no wait: the next tick reads the next frame). */
    private static void feed(long now) {
        CoreCalls.Capability c = CoreHolder.CAPABILITIES.get(CoreProtocol.CAP_FRAMES);
        if (c == null || !java.util.Arrays.asList(c.verbs()).contains(CoreProtocol.FRAMES_FEED)) return;
        try {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_WANT, new String[] {CoreProtocol.FEED_STATS});
            a.put(CoreProtocol.KEY_AFTER, sFeedSeq);
            a.put(CoreProtocol.KEY_WAIT_MS, 0);
            Map<String, Object> r = c.call(CoreProtocol.FRAMES_FEED, a, HUD_CLIENT);
            if (r != null && r.get(CoreProtocol.KEY_APL) instanceof Integer && r.get(CoreProtocol.KEY_SEQ) instanceof Long) {
                sFeedSeq = (Long) r.get(CoreProtocol.KEY_SEQ);
                sApl = (Integer) r.get(CoreProtocol.KEY_APL);
                sP995 = r.get(CoreProtocol.KEY_P995) instanceof Integer ? (Integer) r.get(CoreProtocol.KEY_P995) : -1;
                sFeedAt = now;
            } else if (now - sFeedAt > CoreProtocol.HUD_TTL_MS) {
                sApl = sP995 = -1;                               // no frame for a while (protected video, no capture)
            }
        } catch (Exception e) {
            Log.w(TAG, "feed: " + e);
        }
    }

    private static int light() {
        LightGovernor g = LumenCore.lightGovernor();
        return g == null ? -1 : g.shown();
    }

    private static int lightFull() {
        LightGovernor g = LumenCore.lightGovernor();
        return g == null ? -1 : g.full();
    }

    /**
     * The signal's transfer for the frames feed ("sdr", "pq", "hlg", "" unknown) from the last signal read; an old
     * read (over 3 s) asks for a new one on the HUD thread, never on the caller's (the feed answers at once).
     */
    static String transfer() {
        long now = SystemClock.uptimeMillis();
        if ((sHdrAt < 0 || now - sHdrAt > 3 * SIGNAL_MS) && (sAskAt < 0 || now - sAskAt >= SIGNAL_MS)) {
            sAskAt = now;
            LOOP.execute(OverlayCaps::readSignal);
        }
        return sHdrAt < 0 || now - sHdrAt > 10 * SIGNAL_MS ? "" : HudCap.transfer(sHdr);
    }
}
