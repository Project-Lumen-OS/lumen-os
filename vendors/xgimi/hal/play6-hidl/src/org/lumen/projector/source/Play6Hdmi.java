// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.audio.StockVolume;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SourceFollow;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.game.GameMode;
import org.lumen.projector.hal.AspectRatio;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.power.PowerActions;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The one HDMI input of the Play 6: what this projector does beside the input window (lumen-hdmi InputWindow through
 * GmpfInputWindow).
 * <ul>
 *   <li>While HDMI is shown the game mode looks for a console, {@value #CEC_SETTLE_MS} ms after the session, after a CEC
 *       device came or went and after an input got its name (a CEC name arrives after "Playback_1").</li>
 *   <li>Once per process a stored aspect ratio above the vendor's range (an old Lumen wrote 5) goes back to auto.</li>
 *   <li>Debug, only with {@value #PROP_FALLBACK} = 1: after a switch to HDMI the signal status (592, nobody has checked it
 *       here) is read every {@value #STABLE_POLL_MS} ms for up to {@value #STABLE_MAX_MS} ms, and the first stable signal
 *       gets the full display area once (659).</li>
 *   <li>The watched device turns off: the projector sleeps the way its power key does.</li>
 * </ul>
 */
public final class Play6Hdmi {
    private static final String TAG = "LumenHdmi";
    static final String PROP_FALLBACK = "persist.lumen.p6.hdmi_fallback";
    static final long STABLE_POLL_MS = 300, STABLE_MAX_MS = 6_000;
    /** 592 of a stable signal, as the status of the TV event 0. */
    static final int SIGNAL_STABLE = 3;
    static final long CEC_SETTLE_MS = 1_500;

    private static final AtomicInteger GAME_CHECK = new AtomicInteger(), FALLBACK = new AtomicInteger();
    private static volatile Context sApp;
    /** HDMI is shown. */
    private static volatile boolean sShown;
    /** Main thread: hears the names of the inputs while HDMI is shown. */
    private static TvInputManager.TvInputCallback sInputs;
    /** HAL thread: the stored aspect ratio was looked at. */
    private static boolean sAspectChecked;

    private Play6Hdmi() {}

    /** Play6Modules at the start gate, before the HAL connects. No HAL call here. */
    public static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        sApp = app;
        InputWindow.get().addListener(Play6Hdmi::onPort);
        GmpfInputWindow.install(app, new GmpfInputWindow.Model() {
            /** One HDMI input, whatever number the HDMI app has for it. */
            @Override public int sourceOf(int port) { return Play6Gmpf.SOURCE_HDMI1; }

            @Override public void afterSwitch(int source, boolean accepted) {
                int turn = FALLBACK.incrementAndGet();
                if (accepted && source == Play6Gmpf.SOURCE_HDMI1 && fallback()) {
                    Hal.runDelayed((g, g2) -> waitStable(g, turn, 0), STABLE_POLL_MS);
                }
            }
        });
        SourceFollow.install(app, () -> Ui.main().post(() -> PowerActions.sleep("HDMI device off")));
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { InputWindow.get().onScreenOn(); }
        }, new IntentFilter(Intent.ACTION_SCREEN_ON), Context.RECEIVER_EXPORTED);
    }

    /** One line for Projector settings > Diagnostics. */
    public static String describe() {
        return InputWindow.get().describe() + "; " + StockVolume.describe()
                + (fallback() ? "; fallback " + PROP_FALLBACK + "=1" : "");
    }

    /**
     * game/HdmiEventReceiver (Family.hdmiEvent), main thread: the HDMI_EVENT broadcast of org.lumen.tvinput, extras port
     * (int), active (boolean), reason ("session" | "cec_added" | "cec_removed").
     */
    public static void onEvent(Intent i) {
        String reason = i.getStringExtra("reason");
        int port = i.getIntExtra("port", -1);
        boolean active = i.getBooleanExtra("active", false);
        Log.i(TAG, "HDMI_EVENT " + reason + " port=" + port + " active=" + active);
        if ("session".equals(reason)) InputWindow.get().onSession(port, active);
        else checkGame("CEC " + reason);
    }

    /** HAL thread, after every decision of the input window. */
    private static void onPort(int port) {
        final boolean shown = port != InputWindow.NONE;
        sShown = shown;
        Ui.main().post(() -> watchInputs(shown));
        if (!shown) return;
        Hal.run((g, g2) -> repairAspect(g));
        checkGame("HDMI shown");                                // a CEC name settles first
    }

    /** Any thread: the console check {@link #CEC_SETTLE_MS} ms from now, a newer request takes its place. */
    private static void checkGame(String why) {
        if (!sShown) return;
        final int mine = GAME_CHECK.incrementAndGet();
        Hal.runDelayed((g, g2) -> {
            if (mine == GAME_CHECK.get() && sShown) GameMode.onHdmiShown(sApp, g, g2, why);
        }, CEC_SETTLE_MS);
    }

    /** HAL thread, once per process while HDMI is on the window: 664 above 4 -> 665(2). */
    private static void repairAspect(Play6Gmpf g) throws Exception {
        if (sAspectChecked || g.getCurrentInputSource() != Play6Gmpf.SOURCE_HDMI1) return;          // 696
        int a = g.getAspectRatioRaw();                                                              // 664
        sAspectChecked = true;
        if (a <= Play6Gmpf.ASPECT_MAX) return;
        Log.i(TAG, "aspect ratio " + a + " is outside the vendor range: 665(2) -> " + g.setAspectRatio(AspectRatio.AUTO));
    }

    /** Main thread. */
    private static void watchInputs(boolean on) {
        try {
            TvInputManager tim = sApp.getSystemService(TvInputManager.class);
            if (tim == null || on == (sInputs != null)) return;
            if (!on) {
                tim.unregisterCallback(sInputs);
                sInputs = null;
                return;
            }
            TvInputManager.TvInputCallback cb = new TvInputManager.TvInputCallback() {
                @Override public void onInputAdded(String inputId) { checkGame("input added"); }

                @Override public void onTvInputInfoUpdated(TvInputInfo info) { checkGame("input renamed"); }
            };
            tim.registerCallback(cb, Ui.main());
            sInputs = cb;
        } catch (Throwable t) {
            Log.w(TAG, "TV input callback: " + t);
        }
    }

    // ================================================================== debug fallback

    private static boolean fallback() {
        return SystemProperties.getInt(PROP_FALLBACK, 0) == 1;
    }

    /** HAL thread: 592 until it is stable (then 659 once) or {@link #STABLE_MAX_MS}; a newer switch ends it. */
    private static void waitStable(Play6Gmpf g, int turn, long waited) throws Exception {
        if (turn != FALLBACK.get()) return;
        if (g.getSignalStatus() == SIGNAL_STABLE) {                                                 // 592
            Log.i(TAG, "fallback: 659 full display area -> " + g.setFullDisplayArea() + " (stable after " + waited + " ms)");
            return;
        }
        if (waited + STABLE_POLL_MS > STABLE_MAX_MS) {
            Log.w(TAG, "fallback: no stable signal in " + STABLE_MAX_MS + " ms, 659 not sent");
            return;
        }
        Hal.runDelayed((g1, g2) -> waitStable(g1, turn, waited + STABLE_POLL_MS), STABLE_POLL_MS);
    }
}
