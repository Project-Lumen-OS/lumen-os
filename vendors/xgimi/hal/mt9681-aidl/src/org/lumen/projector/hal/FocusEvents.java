// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.projector.AfCardOverlay;
import org.lumen.projector.AfTipsOverlay;
import org.lumen.projector.Mt9681AfCardHost;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.diag.FocusLog;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.wallcolor.WallColor;

/**
 * The process's one vendor focus callback (ProjectorFocusManager 1 setFocusCallback, stock SystemUI
 * ProjectorFocusManagerWrapper.initCallback at its start) and the one place its events go: the wall colour messages
 * (11001) to lumen-wallcolor, then the auto keystone screen (core AkScreen: 105 .. 118, it says which it took), the
 * projector's own autofocus tips (core AfTipsOverlay: 336, the X50 and TITAN lines' autofocus without a test picture),
 * every other type to the autofocus card (core AfCardOverlay: 4 / 8 / 10 / 333 / 334 / 335 open it, 5 / 7 / 2 close it).
 * Registered at the app's start and after every new start of the vendor process, polled until it answers, and at SCREEN_ON
 * when it is not there yet; the wall colour start registers the same sink.
 * Without it the vendor's autofocus never sees its card and ends its camera passes after "wait ui open time out".
 */
public final class FocusEvents {
    private static final String TAG = "LumenFocus";
    /** As the AI picture start: poll every 2 s for up to 60 s while the vendor service comes up. */
    static final long START_POLL_MS = 2_000;
    static final long START_MAX_MS = 60_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** What came last, for the diagnostics. */
    public static final FocusLog LOG = new FocusLog();
    /** The app, for the tips window; set by {@link #install}. */
    private static volatile Context sApp;

    private FocusEvents() {}

    /** Process start: the auto keystone screen and the card answer through this app, then the callback is registered. */
    public static void install(Context c) {
        sApp = c.getApplicationContext();
        AkOverlay.install(c);
        GeometryOwner.keystone(AkOverlay::isActive);              // also a keystone that the vendor started by itself
        AfCardOverlay.install(new Mt9681AfCardHost(c));
        Gmpf.whenVendorDied(() -> register(0));
        register(0);
    }

    /** SCREEN_ON: the callback if the vendor has not got it yet; a no-op otherwise. */
    public static void onScreenOn() {
        HalThread.post("focus callback screen on", g -> {
            if (g.events.focusCallbackSet(FocusEvents::onEvent)) Log.i(TAG, "focus event callback registered again (new vendor binder)");
        });
    }

    private static void register(long waited) {
        HalThread.postDelayed("focus callback", g -> {
            try {
                g.events.focusCallbackSet(FocusEvents::onEvent);
            } catch (Exception e) {
                if (waited >= START_MAX_MS) {
                    Log.w(TAG, "focus event callback: no vendor for " + START_MAX_MS / 1000 + " s: " + e);
                    return;
                }
                register(waited + START_POLL_MS);
                return;
            }
            Log.i(TAG, "focus event callback registered");
        }, waited == 0 ? 0 : START_POLL_MS);
    }

    /** A vendor focus event, on a binder thread: only posts. */
    public static void onEvent(int type, String value) {
        if (WallColor.onFocusEvent(type, value)) return;
        LOG.add(type, value);
        MAIN.post(() -> {
            Screensaver.onFocusEvent(type);
            try {
                if (AkOverlay.onFocusEvent(type, value)) return;
            } catch (Throwable t) {
                Log.w(TAG, "AkOverlay.onFocusEvent(" + type + "): " + t);
            }
            try {
                Context app = sApp;
                if (app != null && AfTipsOverlay.onFocusEvent(app, type, value)) return;
            } catch (Throwable t) {
                Log.w(TAG, "AfTipsOverlay.onFocusEvent(" + type + "): " + t);
            }
            try {
                AfCardOverlay.onFocusEvent(type);
            } catch (Throwable t) {
                Log.w(TAG, "AfCardOverlay.onFocusEvent(" + type + "): " + t);
            }
        });
    }
}
