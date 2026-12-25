// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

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
import org.lumen.signal.Need;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalState;

/**
 * What modules may show over the picture, on a unit: the capabilities "overlay" (OverlayCap: one module card at a time)
 * and "hud" (HudCap: the line of the Store module Picture HUD with the other modules' fields), drawn by the projector
 * app's one passive overlay window each (CoreOverlay), hidden while a Lumen panel, a tool screen or the screen saver is
 * up or the screen is off. Nothing is read here for the line but the light on screen, which Core knows from its light
 * governor. Every family. And the transfer of the frames feed ({@link #transfer}).
 */
final class OverlayCaps {
    /** The frames feed as a client of the signal state: the HDR kind, of a film an app plays too. */
    private static final Object FEED = "frames feed";
    private static final Need KIND = Need.of(2_000, SignalItem.HDR).localHdr();
    /** The feed answers several times a second, its wish to the state is renewed once. */
    private static final long RENEW_MS = SignalState.LEASE_MS / 3;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ScheduledExecutorService LOOP = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LumenHud");
        t.setDaemon(true);
        return t;
    });
    private static volatile long sWished = -RENEW_MS;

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

    /**
     * The signal's transfer for the frames feed ("sdr", "pq", "hlg", "" unknown), as the projector's one signal state knows
     * it now: another input's kind is never in it. The feed answers at once, so a first one can say unknown.
     */
    static String transfer() {
        SignalState s = SignalState.running();
        if (s == null) return "";
        long now = SystemClock.uptimeMillis();
        if (now - sWished >= RENEW_MS) {
            sWished = now;
            s.lease(FEED, KIND);
        }
        return HudCap.transfer(s.now().hdrType());
    }
}
