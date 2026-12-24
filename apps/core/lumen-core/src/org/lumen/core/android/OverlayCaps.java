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
import java.util.function.Predicate;

import org.lumen.core.CoreCalls;
import org.lumen.core.HudCap;
import org.lumen.core.LightGovernor;
import org.lumen.core.OverlayCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.ui.CoreOverlay;

/**
 * What modules may show over the picture, on a unit: the capabilities "overlay" (OverlayCap: one module card at a time)
 * and "hud" (HudCap: the line of the Store module Picture HUD with the other modules' fields), drawn by the projector
 * app's one passive overlay window each (CoreOverlay), hidden while a Lumen panel, a tool screen or the screen saver is
 * up or the screen is off. Nothing is read here for the line but the light on screen, which Core knows from its light
 * governor. Every family. And the transfer of the frames feed ({@link #transfer}).
 */
final class OverlayCaps {
    private static final String TAG = "LumenHud";
    /** The signal type is read at most once a second (ReadingCaps.MIN_MS). */
    static final long SIGNAL_MS = ReadingCaps.MIN_MS;
    /** Core itself as a reader of the signal. */
    private static final Object CORE = new CoreCalls.Caller(false, true, "lumen-hud");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ScheduledExecutorService LOOP = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LumenHud");
        t.setDaemon(true);
        return t;
    });
    /** The last signal read: its hdr_type (null unknown) and when (uptime ms, -1 never). */
    private static volatile Integer sHdr;
    private static volatile long sHdrAt = -1, sAskAt = -1;

    private OverlayCaps() {}

    /** Both capabilities and the overlay window's hide signal. Main thread. */
    static void install(Context app, ModuleRuns runs) {
        CoreOverlay screen = CoreOverlay.get(app);
        Predicate<Object> rowOn = client -> client instanceof CoreCalls.Caller && ((CoreCalls.Caller) client).pkg != null
                && runs.running(((CoreCalls.Caller) client).pkg);
        OverlayCap cards = new OverlayCap(SystemClock::uptimeMillis, rowOn, card -> MAIN.post(() -> screen.card(card)));
        HudCap[] hud = {null};
        hud[0] = new HudCap(CoreHolder.EVENTS, SystemClock::uptimeMillis, rowOn, new Light(), new HudCap.Sink() {
            private ScheduledFuture<?> tick;

            @Override public void line(String text) { MAIN.post(() -> screen.line(text)); }

            @Override public void on(boolean on) {               // the watch over the line's module, only while it has one
                if (tick != null) tick.cancel(false);
                tick = on ? LOOP.scheduleWithFixedDelay(hud[0]::tick, 1, 1, TimeUnit.SECONDS) : null;
            }
        });
        LumenCore.capability(CoreProtocol.CAP_OVERLAY, cards);
        LumenCore.capability(CoreProtocol.CAP_HUD, hud[0]);
        screen.watch(by -> {                                    // a panel, a tool screen, the screen saver, screen off
            cards.setHidden(by);
            hud[0].setHidden(by);
        });
    }

    /** The light on screen: the family's light governor, where it has one. */
    private static final class Light implements HudCap.Light {
        @Override public int shown() {
            LightGovernor g = LumenCore.lightGovernor();
            return g == null ? -1 : g.shown();
        }

        @Override public int full() {
            LightGovernor g = LumenCore.lightGovernor();
            return g == null ? -1 : g.full();
        }
    }

    /** The family's signal reader through the "signal" capability (its own one read a second at most). */
    private static void readSignal() {
        CoreCalls.Capability c = CoreHolder.CAPABILITIES.get(CoreProtocol.CAP_SIGNAL);
        if (c == null) return;
        try {
            Map<String, Object> r = c.call("info", new HashMap<>(), CORE);
            Object t = r == null ? null : r.get("hdr_type");
            signalRead(t instanceof Integer ? (Integer) t : null);
        } catch (Exception e) {
            Log.w(TAG, "signal: " + e);
        }
    }

    /** A signal read of anyone (a module's signal.info): the feed's transfer follows it. */
    static void signalRead(Integer hdrType) {
        sHdr = hdrType;
        sHdrAt = SystemClock.uptimeMillis();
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
